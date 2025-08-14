package com.hmdp.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RedissonConfig {

    @Bean
    public RedissonClient redissonClient() {
        Config redissonConfig = new Config();
        // 配置redis服务器的地址和密码
        redissonConfig.useSingleServer().setAddress("redis://127.0.0.1:6379").setPassword("07040019");

        return Redisson.create(redissonConfig);
    }

//    @Bean
//    public RedissonClient redissonClient2() {
//        Config redissonConfig = new Config();
//        // 配置redis服务器的地址和密码
//        redissonConfig.useSingleServer().setAddress("redis://127.0.0.1:6380").setPassword("07040019");
//        return Redisson.create(redissonConfig);
//    }
//
//    @Bean
//    public RedissonClient redissonClient3() {
//        Config redissonConfig = new Config();
//        // 配置redis服务器的地址和密码
//        redissonConfig.useSingleServer().setAddress("redis://127.0.0.1:6381").setPassword("07040019");
//        return Redisson.create(redissonConfig);
//    }

}
