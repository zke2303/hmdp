package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.dto.ScrollResult;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Follow;
import com.hmdp.entity.User;
import com.hmdp.mapper.BlogMapper;
import com.hmdp.service.IBlogService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.service.IFollowService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RedisConstants;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
@Slf4j
public class BlogServiceImpl extends ServiceImpl<BlogMapper, Blog> implements IBlogService {


    @Resource
    private IUserService userService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private IFollowService followService;

    private static final String BLOG_LIKED_KEY = "blog:liked:";


    /**
     * 发布博文
     * @param blog 博文
     * @return 博文的id
     */
    @Override
    public Result saveBlog(Blog blog) {
        // 1.获取用户id
        long userId = UserHolder.getUser().getId();
        // 2.设置博文的用户信息
        blog.setUserId(userId);
        // 3.保存博文信息
        boolean success = save(blog);
        log.info("保存成功!");
        if (!success) {
            return Result.fail("保存失败!");
        }
        // 4.把保存的博文发送给粉丝
        // 4.1 获取所有粉丝
        List<Follow> follows = followService.query().eq("follow_user_id", userId).list();
        // 4.2 推送博文给所有的粉丝
        follows.forEach(follow -> {
            long id = follow.getUserId();
            String key = RedisConstants.FEED_KEY + id;
            stringRedisTemplate.opsForZSet().add(key, blog.getId().toString(), System.currentTimeMillis());
        });
        log.info("发送成功!");
        return Result.ok(blog.getId());
    }

    /**
     * 根据id查询博文
     * @param id 博文的id
     * @return 博文的信息
     */
    @Override
    public Result queryBlogById(Long id) {
        // 获取博文
        Blog blog = getById(id);
        // 判断博文是否存在
        if (blog == null) {
            return Result.fail("博文不存在！");
        }
        queryBlogUser(blog);
        // 返回博文
        isBlogLiked(blog);
        return Result.ok(blog);
    }


    /**
     * 进行关注和取关用户
     * @param id 用户id
     * @return 无
     */
    @Override
    public Result likeBlog(Long id) {
        String key = BLOG_LIKED_KEY + id;
        Long userId = UserHolder.getUser().getId();
        // 查询博文
        Blog blog = getById(id);
        Double score = stringRedisTemplate.opsForZSet().score(key, userId.toString());
        // 判断是否点过赞
        if (score == null) {
            // 没有点过赞
            boolean isSuccess = update().setSql("liked = liked + 1").eq("id", id).update();
            if (isSuccess) {
                stringRedisTemplate.opsForZSet().add(key, userId.toString(), System.currentTimeMillis());
            }
        } else {
            // 点过赞
            boolean isSuccess = update().setSql("liked = liked - 1").eq("id", id).update();
            if (isSuccess) {
                stringRedisTemplate.opsForZSet().remove(key, userId.toString());
            }
        }

        return Result.ok();
    }



    @Override
    public Result queryHotBlog(Integer current) {
        // 根据用户查询
        Page<Blog> page = query()
                .orderByDesc("liked")
                .page(new Page<>(current, SystemConstants.MAX_PAGE_SIZE));
        // 获取当前页数据
        List<Blog> records = page.getRecords();
        // 查询用户
        records.forEach(blog -> {
            this.queryBlogUser(blog);
            this.isBlogLiked(blog);
        });
        return Result.ok(records);
    }


    /**
     * 点赞排行榜
     * @param id 博文id
     * @return
     */
    @Override
    public Result queryBlogLikes(Long id) {
        String key = BLOG_LIKED_KEY + id;
        // 查询点过赞的用户id
        Set<String> top5 = stringRedisTemplate.opsForZSet().range(key, 0, 4);

        if (top5 == null || top5.isEmpty()) {
            return Result.ok(Collections.emptyList());
        }
        // 解析成id
        List<Long> ids = top5.stream().map(Long::valueOf).collect(Collectors.toList());
        String idsStr = StrUtil.join(",", ids);
        // 查询用户信息
        List<UserDTO> userDTO = userService.query().in("id", ids)
                .last("order by field(id, " + idsStr + ")")
                .list()
                .stream()
                .map(user -> BeanUtil.copyProperties(user, UserDTO.class))
                .collect(Collectors.toList());

        return Result.ok(userDTO);
    }

    /**
     * 查询用户当前发布的博文
     * @param current
     * @param id 用户id
     * @return
     */
    @Override
    public Result queryBlogByUserId(Long current, Long id) {
        // 查询这个用户发布的所有博文
        Page<Blog> blogPage = query().eq("user_id", id).page(new Page<>(current, SystemConstants.MAX_PAGE_SIZE));
        // 获取当前页的博文
        List<Blog> records = blogPage.getRecords();
        return Result.ok(records);
    }


    /**
     * 滚动分页
     * @param max 上一次查询的最小时间戳
     * @param offset 偏移量
     * @return 关注博主推送的博文
     */
    @Override
    public Result queryBlogOfFollow(Long max, Integer offset) {
        // 1.获取当前登入的用户id
        Long userId = UserHolder.getUser().getId();
        String key = RedisConstants.FEED_KEY + userId;
        // 2.接受关注的博文推送的博文
        Set<ZSetOperations.TypedTuple<String>> typedTuples = stringRedisTemplate.opsForZSet().reverseRangeByScoreWithScores(
                key,
                0,
                max,
                offset,
                2
        );

        // 3.非空判断
        if (typedTuples == null || typedTuples.isEmpty()) {
            log.info("当前关注的博文没有发布过博文!");
            return Result.ok(Collections.emptyList());
        }

        // 4.解析数据，blogId、minTime、offset
        List<Long> ids = new ArrayList<>(typedTuples.size());
        long minTime = 0L;
        int os = 1;

        for (ZSetOperations.TypedTuple<String> tuple : typedTuples) {
            log.info("typedTuple-value:{}", tuple.getValue());
            // 获取每一个博文的id
            ids.add(Long.valueOf(tuple.getValue()));
            // 获取时间戳
            long score = tuple.getScore().longValue();
            if (score == minTime) {
                os++;
            }else {
                minTime = score;
                os = 1;
            }
        }

        os = minTime == max ? 0 : os + offset;
        // 根据id查询blog
        String idsStr = StrUtil.join(",", ids);
        List<Blog> blogList = query().in("id", ids).last("order by field(id, " + idsStr + ")").list();


        for (Blog blog : blogList) {
            // 添加用户信息
            queryBlogUser(blog);
            // 判断是否点赞
            isBlogLiked(blog);
        }

        // 封装
        ScrollResult r = ScrollResult.builder()
                .list(blogList)
                .offset(os)
                .minTime(minTime)
                .build();

        return Result.ok(r);
    }


    /**
     * 添加blog的相关信息
     * @param blog 博文
     */
    private void queryBlogUser(Blog blog) {
        Long userId = blog.getUserId();
        User user = userService.getById(userId);
        blog.setName(user.getNickName());
        blog.setIcon(user.getIcon());
    }


    /**
     * 判断是否给这个博文点赞
     * @param blog
     */
    private void isBlogLiked(Blog blog) {
        Long userId = UserHolder.getUser().getId();
        String key = BLOG_LIKED_KEY + blog.getId();

        Double score = stringRedisTemplate.opsForZSet().score(key, userId.toString());

        blog.setIsLike(score != null);
    }
}
