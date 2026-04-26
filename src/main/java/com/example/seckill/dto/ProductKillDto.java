package com.example.seckill.dto;

import lombok.Data;

@Data
public class ProductKillDto {
    private Long userId;
    private Long productId;  // 这里是真正的商品ID！
}