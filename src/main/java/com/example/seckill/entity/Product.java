package com.example.seckill.entity;


import lombok.Data;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.util.Date;

@Data
@TableName("product") // 对应数据库product表
public class Product {
    // 商品ID（自增）
    @TableId(type = IdType.AUTO)
    private Long id; // 商品ID
    private String name; // 商品名
    private BigDecimal price; // 价格（用BigDecimal避免浮点精度问题）
    private Integer stock; // 秒杀库存
    private Integer seckillStatus; // 秒杀状态：0未开始/1进行中/2已结束
    private Date seckillStartTime; // 秒杀开始时间
    private Date seckillEndTime; // 秒杀结束时间
    private Integer version; // 【关键】乐观锁版本号（防超卖）
    // 创建时间
    private Date createTime;
    // 更新时间
    @TableField(update = "NOW()") // 自动更新为当前时间
    private Date updateTime;
}