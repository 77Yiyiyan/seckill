package com.example.seckill.entity;

import lombok.Data;
import java.time.LocalDateTime;

@Data  // 自动生成get、set、toString
public class UserRecord {
    private Long id;
    private Long userId;    // 用户ID
    private Long couponId;  // 优惠券ID
    private LocalDateTime createTime; // 领取时间
}