package com.hmdp.service.impl;

import com.hmdp.dto.Result;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.IVoucherOrderService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.RedisIdWorker;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.aop.framework.AopContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import java.util.Collections;
import java.util.concurrent.*;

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
public class VoucherOrderServiceImpl extends ServiceImpl<VoucherOrderMapper, VoucherOrder> implements IVoucherOrderService {

    @Resource
    private SeckillVoucherServiceImpl seckillVoucherService;

    @Resource
    private RedisIdWorker redisIdWorker;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private VoucherServiceImpl voucherService;

    @Resource
    private RedissonClient redissonClient;


    // lua脚本
    private static final DefaultRedisScript<Long> SECKILL_SCRIPT;

    // 阻塞队列
    private static final BlockingQueue<VoucherOrder> VOUCHER_ORDER_QUEUE = new ArrayBlockingQueue<>(1024 * 1024);

    // 异步处理线程池
    private static final ExecutorService VOUCHER_ORDER_EXECUTOR = Executors.newSingleThreadExecutor();

    // 创建一个代理对象
    private IVoucherOrderService proxy;

    // 内部类， 用来实现异步下单功能
    private class VoucherOrderHandler implements Runnable {
        @Override
        public void run() {
            while (true) {
                // 从阻塞队列中获取任务
                try {
                    VoucherOrder voucherOrder = VOUCHER_ORDER_QUEUE.take();
                    handleVoucherOrder(voucherOrder);
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
            }
        }

        // 使用分布式锁来创建订单
        private void handleVoucherOrder(@NotNull VoucherOrder voucherOrder){
            Long userId = voucherOrder.getUserId();

            // 创建锁对象
            RLock redisLock = redissonClient.getLock("lock:order:" + userId);

            // 尝试获取锁
            boolean isLock = redisLock.tryLock();

            if (!isLock) {
                // 获取锁失败，直接返回或者重试
                log.error("不允许重复下单");
                return;
            }

            // 获取锁成功,
            try {
                //注意：由于是spring的事务是放在threadLocal中，此时的是多线程，事务会失效
                proxy.createVoucherOrder(voucherOrder);
            } finally {
                // 释放锁
                redisLock.unlock();
            }
        }
    }


    @PostConstruct
    private void init() {
        VOUCHER_ORDER_EXECUTOR.submit(new VoucherOrderHandler());
    }

    static {
        SECKILL_SCRIPT = new DefaultRedisScript<>();
        SECKILL_SCRIPT.setLocation(new ClassPathResource("lua/seckill.lua"));
        SECKILL_SCRIPT.setResultType(Long.class);
    }

    /**
     * 实现优惠卷秒杀功能
     * @param voucherId 优惠卷id
     * @return
     */
    @Override
    public Result seckillVoucher(Long voucherId) {
        // 获取用户id
        Long userId = UserHolder.getUser().getId();

        // 1.执行lua脚本, 返回结果： 0: 下单成功， 1: 库存不足， 2: 该用户已经下过单了
        Long executed = stringRedisTemplate.execute(SECKILL_SCRIPT,
                Collections.emptyList(),
                voucherId.toString(),
                userId.toString());

        // 2.判断lua脚本返回结果
        if (!executed.equals(0L)) {
            // 2.1 不等于0， 下单失败
            return Result.fail(executed == 1 ? "库存不足" : "不可重复下单");
        }

        // 3. 有购买资格，把下单信息保存到阻塞队列中
        // 3.1 生成唯一的订单id， 防止他人知道销售量
        long orderId = redisIdWorker.nextId("order");
        // 3.2 封装成VoucherOrder对象
        VoucherOrder voucherOrder = VoucherOrder.builder()
                .voucherId(voucherId)
                .userId(userId)
                .id(orderId)
                .build();
        // 3.2 把VoucherOrder放入消息队列中
        boolean offer = VOUCHER_ORDER_QUEUE.add(voucherOrder);
        // 4. 由于事务是ThreadLocal的， 在这里我们的sql是多线程的，事务会失效，因此采用带来来完成事务
        proxy = (IVoucherOrderService) AopContext.currentProxy();

        return Result.ok(orderId);
    }



    // 创建order
    @Transactional
    public void createVoucherOrder(VoucherOrder voucherOrder) {
        Long userId = voucherOrder.getUserId();
        // 判断当前用户是否已经下过单
        Integer count = query().eq("user_id", userId).count();
        if (count != 0) {
            log.info("该用户已经下过单!");
            return;
        }

        // 使用乐观锁机制来扣减库存
        boolean success = voucherService.update().setSql("stock = stock - 1")
                .eq("voucher_id", voucherOrder.getVoucherId())
                .gt("stock", 0)
                .update();
        if (!success) {
            log.error("库存不足");
            return;
        }

        save(voucherOrder);
    }

}
