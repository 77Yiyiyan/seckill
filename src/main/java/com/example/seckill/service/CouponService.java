package com.example.seckill.service;

import com.example.seckill.entity.Coupon;
import com.example.seckill.entity.UserRecord;
import com.example.seckill.mapper.CouponMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class CouponService {

    private final CouponMapper couponMapper;
    private final UserRecordService userRecordService;  // 注入记录Service
    private final StringRedisTemplate stringRedisTemplate;
    //创建线程池（后台处理MySQL操作）
    private final ExecutorService asyncExecutor = Executors.newFixedThreadPool(10); // 10个后台线程

    // 构造器注入
    public CouponService(CouponMapper couponMapper, UserRecordService userRecordService, StringRedisTemplate stringRedisTemplate) {
        this.couponMapper = couponMapper;
        this.userRecordService = userRecordService;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    //库存预热方法（秒杀前把优惠券库存从MySQL存到redis
    public void preheatCouponStock(Long couponId){
        // 优化点1：直接查主键，走索引，最快
        Coupon coupon = couponMapper.selectById(couponId);
        if (coupon == null) {
            System.out.println("优惠券ID=" + couponId + "不存在");
            return;
        }
        // 优化点2：库存≤0也预热（避免手动改库存后Redis不同步）
        String redisKey = "seckill:coupon:" + couponId;
        // 优化点3：用setIfAbsent避免覆盖？不，预热就是要重置库存，直接set
        stringRedisTemplate.opsForValue().set(redisKey, String.valueOf(coupon.getLeftNum()));
        System.out.println("预热完成：Redis key=" + redisKey + "，库存=" + coupon.getLeftNum());
    }

    // 改造领取优惠券的方法：把MySQL操作异步化
    @Transactional
    public Integer receiveCoupon(Long userId, Long couponId) {
        // ===== 第一步：Redis前置拦截（最核心！先挡掉99%的无效请求）=====
        // 1. 防重复领取：Redis的Set集合存已领券的用户ID（Set的特点：不能存重复值）
        String userKey = "seckill:coupon:" + couponId + ":users"; // 比如 "seckill:coupon:1:users"
        // 判断用户ID是否已经在Set里，在的话说明已经领过了
        Boolean hasReceived = stringRedisTemplate.opsForSet().isMember(userKey, userId.toString());
        if (Boolean.TRUE.equals(hasReceived)) {
            return null; // 已领过，直接返回失败
        }

        // 2. Redis原子扣减库存（关键！解决超卖的核心）
        String stockKey = "seckill:coupon:" + couponId; // 库存的key
        // decr：把Redis里的库存数减1，返回减完后的结果（这个操作是原子的，不会被打断）
        // 比如原来库存是100，减完是99；如果库存是0，减完是-1
        Long remainStock = stringRedisTemplate.opsForValue().decrement(stockKey);
        if (remainStock < 0) {
            // 库存不足，把减错的库存加回来（避免后续用户查库存是负数）
            stringRedisTemplate.opsForValue().increment(stockKey);
            return null; // 库存没了，返回失败
        }

        // ===== 2. MySQL操作（异步，丢给后台线程）=====
        asyncExecutor.submit(() -> {
            // 这里加事务，保证MySQL操作原子性
            doMysqlOperation(userId, couponId);
        });

        // 4. 把用户ID加入Redis的Set，防止重复领取
        stringRedisTemplate.opsForSet().add(userKey, userId.toString());

        // 5. 返回剩余库存（Redis里的库存已经是扣完的，直接返回）
        return remainStock.intValue();
    }

    @Transactional
    public void doMysqlOperation(Long userId, Long couponId) {
        // 1. 检查是否重复领取（双重保险，防止Redis出问题）
        UserRecord record = userRecordService.getCouponRecord(userId, couponId);
        if (record != null) {
            return;
        }

        // 2. 扣库存
        couponMapper.reduceStock(couponId);

        // 3. 插入领取记录
        userRecordService.addCouponRecord(userId, couponId);
    }

}
