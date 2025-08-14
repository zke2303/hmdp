package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.hmdp.dto.Result;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.IVoucherOrderService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.RedisIdWorker;
import com.hmdp.utils.UserHolder;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.aop.framework.AopContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.PostConstruct;
import javax.annotation.Resource;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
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

    // 异步处理线程池
    private static final ExecutorService VOUCHER_ORDER_EXECUTOR = Executors.newSingleThreadExecutor();

    // 创建一个代理对象
    private IVoucherOrderService proxy;


    // 内部类， 用来实现异步下单功能
    private class VoucherOrderHandler implements Runnable {

        String queueName = "stream.orders:";

        @SneakyThrows
        @Override
        public void run() {
            while (true) {
                // 1.获取消息队列中的订单消息, 阻塞式读取
                List<MapRecord<String, Object, Object>> list = stringRedisTemplate.opsForStream().read(
                        Consumer.from("g1", "c1"),
                        StreamReadOptions.empty().count(1).block(Duration.ofSeconds(2)),
                        StreamOffset.create(queueName, ReadOffset.lastConsumed())
                );
                // 2.判断是否获取成功
                // 2.1 如果没有消息， 继续下一次循环
                if (list == null || list.isEmpty()) {
                    continue;
                }

                // 3.解析消息队列中的数据, key file value
                MapRecord<String, Object, Object> mapRecord = list.get(0);
                Map<Object, Object> values = mapRecord.getValue();
                VoucherOrder voucherOrder = BeanUtil.fillBeanWithMap(values, new VoucherOrder(), true);

                try{
                    // 3. 如果获取成功，可以下单
                    handleVoucherOrder(voucherOrder);
                    // 4.ACK确认
                    stringRedisTemplate.opsForStream().acknowledge(queueName, "g1", mapRecord.getId());
                }catch (Exception e){
                    // 如果出现异常，需要去pending list中读取消息，防止漏读
                    while (true) {
                        List<MapRecord<String, Object, Object>> pendingList = stringRedisTemplate.opsForStream().read(
                                Consumer.from("g1", "c1"),
                                StreamReadOptions.empty().count(1),
                                StreamOffset.create(queueName, ReadOffset.from("0"))
                        );
                        // 2.判断是否获取成功
                        // 2.1 如果没有消息， 就不读pending list， 退出这个循环
                        if (pendingList == null ||  pendingList.isEmpty()){
                            break;
                        }

                        // 3.解析消息队列中的数据, key file value
                        mapRecord = pendingList.get(0);
                        values = mapRecord.getValue();
                        voucherOrder = BeanUtil.fillBeanWithMap(values, new VoucherOrder(), true);


                        try {
                            // 处理这个消息
                            handleVoucherOrder(voucherOrder);
                            // ACK确认
                            stringRedisTemplate.opsForStream().acknowledge(queueName, "g1", mapRecord.getId());
                        }catch (Exception e1){
                            log.error("处理pending list异常");
                            Thread.sleep(20);
                            e1.printStackTrace();
                        }
                    }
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
        // 生成唯一的订单id， 防止他人知道销售量
        long orderId = redisIdWorker.nextId("order");
        // 1.执行lua脚本, 返回结果： 0: 下单成功， 1: 库存不足， 2: 该用户已经下过单了
        Long executed = stringRedisTemplate.execute(SECKILL_SCRIPT,
                Collections.emptyList(),
                voucherId.toString(),
                userId.toString(),
                String.valueOf(orderId));

        // 2.判断lua脚本返回结果
        if (!executed.equals(0L)) {
            // 2.1 不等于0， 下单失败
            return Result.fail(executed == 1 ? "库存不足" : "不可重复下单");
        }


        // 3. 有购买资格, 封装成VoucherOrder对象
        VoucherOrder voucherOrder = VoucherOrder.builder()
                .voucherId(voucherId)
                .userId(userId)
                .id(orderId)
                .build();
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
