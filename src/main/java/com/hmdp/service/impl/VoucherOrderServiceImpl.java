package com.hmdp.service.impl;

import com.hmdp.dto.Result;
import com.hmdp.entity.SeckillVoucher;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.IVoucherOrderService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.RedisIdWorker;
import com.hmdp.utils.SimpleRedisLock;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;
import lombok.val;
import org.springframework.aop.framework.AopContext;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;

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
    private VoucherOrderServiceImpl voucherOrderService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Override
    @Transactional
    public Result seckillVoucher(Long voucherId) {
        // 1.查询优惠卷
        SeckillVoucher seckillVoucher = seckillVoucherService.getById(voucherId);
        // 2.判断秒杀是否开始
        LocalDateTime beginTime = seckillVoucher.getBeginTime();
        LocalDateTime endTime = seckillVoucher.getEndTime();
        LocalDateTime now = LocalDateTime.now();
        log.info("beginTime:{}, endTime:{}", beginTime, endTime);
        log.info("now: {}", now.toString());
        if (now.isBefore(beginTime)) {
            return Result.fail("该活动还未开始!");
        }

        if (now.isAfter(endTime)) {
            return Result.fail("活动已经结束!");
        }

        // 3.在活动期， 判断库存是否还有
        long stock = seckillVoucher.getStock();
        if (stock <= 0) {
            return Result.fail("优惠卷库存不足!");
        }


        // 创建锁对象
        String lockKey = "lock:order:" + UserHolder.getUser().getId();
        SimpleRedisLock lock = new SimpleRedisLock(lockKey, stringRedisTemplate);
        // 获取锁
        String value = lock.tryLock(1200L);
        // 判断是否获取成功
        if (value == null) {
            // 获取失败
            return Result.fail("不允许重复下单");
        }
        try {
            IVoucherOrderService proxy = (IVoucherOrderService) AopContext.currentProxy();
            return createVoucherOrder(voucherId);
        } finally {
            // 释放锁
            lock.unLock(value);
        }


    }

    @Transactional
    public Result createVoucherOrder(Long voucherId) {
        // 一人一单
        Long userid = UserHolder.getUser().getId();

        // 查询订单表
        int count = query().eq("user_id", userid)
                .eq("voucher_id", voucherId).count();

        if (count > 0) {
            return Result.fail("你已经该买过了!");
        }

        // 4.使用优惠卷，扣减库存
        // 乐观锁 sql: update tb_seckill_voucher set stock = stock - 1 where voucher_id = ? and stock = ?
        boolean success = seckillVoucherService.update()
                .setSql("stock = stock - 1")
                .eq("voucher_id", voucherId)
                .ge("stock", 0)
                .update();

        if (!success){
            return Result.fail("优惠卷库存不足!");
        }

        // 5.创建订单
        VoucherOrder voucherOrder = new VoucherOrder();

        voucherOrder.setId(redisIdWorker.nextId("order"));
        voucherOrder.setVoucherId(voucherId);
        log.info("user: {}", UserHolder.getUser());
        voucherOrder.setUserId(userid);

        save(voucherOrder);

        return Result.ok(voucherOrder);
    }


}
