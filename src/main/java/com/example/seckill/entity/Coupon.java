package com.example.seckill.entity;


import lombok.Data;
import java.time.LocalDateTime;

@Data
public class Coupon {
    private Long id;            //优惠券的唯一ID，主键
    private String couponName;  //优惠券的名字
    private Integer total;      //发放的总数量
    private Integer leftNum;    //剩余可领取的数量
    private LocalDateTime createTime;
}
