package com.hmdp.service;

import com.hmdp.dto.Result;
import com.hmdp.entity.Blog;
import com.baomidou.mybatisplus.extension.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
public interface IBlogService extends IService<Blog> {

    /**
     * 发布博文
     * @param blog 博文
     * @return 博文的id
     */
    Result saveBlog(Blog blog);

    /**
     * 根据id查询博文
     * @param id 博文的id
     * @return 博文的信息
     */
    Result queryBlogById(Long id);

    /**
     * 进行关注和取关用户
     * @param id 用户id
     * @return 无
     */
    Result likeBlog(Long id);

    Result queryHotBlog(Integer current);


    /**
     * 点赞排行榜
     * @param id 博文id
     * @return
     */
    Result queryBlogLikes(Long id);

    /**
     * 查询用户当前发布的博文
     * @param current
     * @param id 用户id
     * @return
     */
    Result queryBlogByUserId(Long current, Long id);


    /**
     *
     * @param max 上一次查询的最小时间戳
     * @param offset 偏移量
     * @return 关注博主推送的博文
     */
    Result queryBlogOfFollow(Long max, Integer offset);
}
