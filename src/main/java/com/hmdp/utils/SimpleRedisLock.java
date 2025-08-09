package com.hmdp.utils;

import cn.hutool.core.lang.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.Collections;

import java.util.concurrent.TimeUnit;

/**
 * **基于Redis的分布式锁实现**
 *
 * <p>本实现使用Redis的`setnx`（即`setIfAbsent`）命令来获取锁，并为锁设置过期时间，以防止死锁。</p>
 * <p>为了保证锁的安全性，即确保只有加锁的线程才能解锁，在锁的值中存储了一个唯一的UUID。</p>
 */


public class SimpleRedisLock implements ILock {


    private final StringRedisTemplate stringRedisTemplate;
    private final String key;

    public SimpleRedisLock(String key, StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.key = key;
    }

    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT;


    static {
        UNLOCK_SCRIPT = new DefaultRedisScript<>();
        UNLOCK_SCRIPT.setLocation(new ClassPathResource("lua/RedisLock.lua"));
        // 关键改动：设置脚本的返回类型为 Long
        UNLOCK_SCRIPT.setResultType(Long.class);
    }


    /**
     * **尝试获取锁**
     *
     * <p>使用`setnx`命令尝试在Redis中设置一个带有唯一ID的键，只有当键不存在时才设置成功。</p>
     * <p>同时，为这个键设置一个过期时间（TTL），以防止因程序异常导致锁无法被释放而造成死锁。</p>
     *
     * @param timeOut 锁的过期时间，单位为秒。
     * @return 如果成功获取到锁，返回一个用于解锁的唯一ID（UUID）；否则返回`null`。
     */
    public String tryLock(Long timeOut){
        // 1. 生成一个唯一的ID，用于标识当前线程，确保只能释放自己的锁。
        String uuid = UUID.randomUUID().toString(true);

        // 2. 尝试在Redis中设置键值对，只有当键不存在时才成功。
        //    同时，为这个键设置过期时间，确保锁最终会被释放。
        Boolean result = stringRedisTemplate.opsForValue()
                .setIfAbsent(key, uuid, timeOut, TimeUnit.SECONDS);

        // 3. 检查是否成功获取到锁。
        if (Boolean.TRUE.equals(result)) {
            // 成功获取锁，返回UUID
            return uuid;
        }

        // 4. 获取锁失败
        return  null;
    }


    /**
     * **释放锁**
     *
     * <p>该方法会先从Redis中获取锁的值，并与当前线程的UUID进行比对，以防止误删其他线程的锁。</p>
     * <p>如果值匹配，则删除对应的键，完成解锁操作。</p>
     *
     * @param value 获取锁时返回的唯一ID（UUID）
     */
    public void unLock(String value){
        stringRedisTemplate.execute(UNLOCK_SCRIPT,
                Collections.singletonList(key),
                value
                );
    }
}
