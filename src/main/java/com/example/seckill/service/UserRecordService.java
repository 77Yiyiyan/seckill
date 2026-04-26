package com.example.seckill.service;

import com.example.seckill.entity.UserRecord;
import com.example.seckill.mapper.UserRecordMapper;
import org.springframework.stereotype.Service;

@Service  // 业务类
public class UserRecordService {

    // 注入Mapper
    private final UserRecordMapper userRecordMapper;

    public UserRecordService(UserRecordMapper userRecordMapper) {
        this.userRecordMapper = userRecordMapper;
    }

    // 查询用户是否已经领过券
    // ====================== 优惠券 ======================
    public UserRecord getCouponRecord(Long userId, Long couponId) {
        return userRecordMapper.selectByUserAndCoupon(userId, couponId);
    }

    public int addCouponRecord(Long userId, Long couponId) {
        return userRecordMapper.insertCouponRecord(userId, couponId);
    }

    // ====================== 商品秒杀 ======================
    public UserRecord getProductRecord(Long userId, Long productId) {
        return userRecordMapper.selectByUserAndProduct(userId, productId);
    }

    public int addProductRecord(Long userId, Long productId) {
        return userRecordMapper.insertProductRecord(userId, productId);
    }
}