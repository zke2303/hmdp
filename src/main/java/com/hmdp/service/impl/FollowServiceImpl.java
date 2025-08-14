package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.BooleanUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.conditions.query.QueryChainWrapper;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Follow;
import com.hmdp.entity.User;
import com.hmdp.mapper.FollowMapper;
import com.hmdp.service.IFollowService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.service.IUserService;
import com.hmdp.utils.UserHolder;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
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
public class FollowServiceImpl extends ServiceImpl<FollowMapper, Follow> implements IFollowService {

    @Resource
    private IUserService userService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;
    /**
     * 关注好友
     * @param followUserId 要关注的用户id
     * @param isFollow 是否关注
     * @return
     */
    @Override
    public Result follow(Long followUserId, Boolean isFollow) {
        // 获取当前登入的用户id
        Long userId = UserHolder.getUser().getId();
        String key = "follows:" + userId;
        // 查询要关注的用户
        User followUser = userService.getById(followUserId);
        // 判断要被关注的用户是否存在
        if (followUser == null) {
            return Result.fail("用户不存在");
        }

        // 判断是取消关注还是关注
        if (BooleanUtil.isTrue(isFollow)) {
            // 封装成对象
            Follow follow = Follow.builder()
                    .userId(userId)
                    .followUserId(followUserId)
                    .build();
            // 关注
            boolean isSuccess = save(follow);
            // 保存到redis中的set集合中，
            if (isSuccess) {
                stringRedisTemplate.opsForSet().add(key, followUserId.toString());
            }
        }else {
            // 取消关注
            boolean isSuccess = remove(new QueryWrapper<Follow>().eq("user_id", userId).eq("follow_user_id", followUserId));
            // 从set中移除
            if (isSuccess) {
                stringRedisTemplate.opsForSet().remove(key, followUserId.toString());
            }
        }
        return Result.ok();
    }



    /**
     * 查询是否关注
     * @param followUserId 要查询的用户id
     * @return
     */
    @Override
    public Result isFollow(Long followUserId) {
        // 获取当前用户id
        Long userId = UserHolder.getUser().getId();
        // 查询要关注的用户
        User followUser = userService.getById(followUserId);
        // 判断要被关注的用户是否存在
        if (followUser == null) {
            return Result.fail("用户不存在");
        }
        // 查询当前登入用户是否关注过这个博主
        Integer count = query().eq("user_id", userId).eq("follow_user_id", followUserId).count();
        return Result.ok(count > 0);
    }



    /**
     * 查询共同关注
     * @param followUserId 关注的用户id
     * @return
     */
    @Override
    public Result followCommons(Long followUserId) {
        // 获取当前登入的用户id
        Long userId = UserHolder.getUser().getId();
        String key1 = "follows:" + userId;
        String key2 = "follows:" + followUserId;

        Set<String> intersect = stringRedisTemplate.opsForSet().intersect(key1, key2);

        if (intersect == null || intersect.isEmpty()) {
            // 无交集
            return Result.ok(Collections.emptyList());
        }

        // 解析数据，装换成Long类型
        List<Long> userIdList = intersect.stream().map(Long::valueOf).collect(Collectors.toList());

        // 查询用户信息
        List<UserDTO> userDTOS = userService.listByIds(userIdList).stream()
                .map(user -> BeanUtil.copyProperties(user, UserDTO.class))
                .collect(Collectors.toList());

        return Result.ok(userDTOS);
    }

}
