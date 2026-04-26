package com.example.seckill.service;

import com.example.seckill.entity.Product;
import com.baomidou.mybatisplus.extension.service.IService;


public interface ProductService extends IService<Product> {

    // 根据ID查商品
    Product getProductById(Long productId);

    // 秒杀扣库存
    boolean seckillDeductStock(Long productId);

    // 重置库存（测试用）
    void resetStock(Long productId, Integer stock);

    // 1. 商品库存预热（把库存从MySQL加载到Redis）
    void preheatProductStock(Long productId);

    // 2. 高并发秒杀核心方法（带用户维度防重+Redis拦截）
    Boolean seckillProduct(Long userId, Long productId);

    // 3. 校验秒杀时间是否合法
    boolean checkSeckillTime(Product product);
}