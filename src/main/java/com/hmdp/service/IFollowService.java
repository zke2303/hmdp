package com.hmdp.service;

import com.hmdp.dto.Result;
import com.hmdp.entity.Follow;
import com.baomidou.mybatisplus.extension.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
public interface IFollowService extends IService<Follow> {

    /**
     * 关注好友
     * @param followUserId 要关注的用户id
     * @param isFollow 是否关注
     * @return
     */
    Result follow(Long followUserId, Boolean isFollow);



    /**
     * 查询是否关注
     * @param followUserId 要查询的用户id
     * @return
     */
    Result isFollow(Long followUserId);



    /**
     * 查询共同关注
     * @param followUserId 关注的用户id
     * @return
     */
    Result followCommons(Long followUserId);

}
