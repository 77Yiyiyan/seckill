package com.example.seckill.config;

import com.example.seckill.entity.Product;
import com.example.seckill.mapper.ProductMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.util.List;

/**
 * 新增库存对账任务，兜底解决Redis和MySQL库存不一致问题
 */
@Component
public class StockCheckTask {


    private final ProductMapper productMapper;
    private final StringRedisTemplate stringRedisTemplate;

    private static final String PRODUCT_STOCK_KEY = "seckill:product:stock:";

    public StockCheckTask(ProductMapper productMapper, StringRedisTemplate stringRedisTemplate) {
        this.productMapper = productMapper;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    // 每5分钟执行一次对账（生产环境可调整）
    @Scheduled(fixedRate = 5 * 60 * 1000)
    public void checkStockConsistency() {
        List<Product> products = productMapper.selectList(null);
        for (Product product : products) {
            Long productId = product.getId();
            String redisKey = PRODUCT_STOCK_KEY + productId;

            // 获取Redis库存
            String redisStockStr = stringRedisTemplate.opsForValue().get(redisKey);
            Integer redisStock = redisStockStr == null ? 0 : Integer.parseInt(redisStockStr);
            // 获取MySQL库存
            Integer mysqlStock = product.getStock();

            // 对账并修复（以MySQL为准，因为MySQL是持久化存储）
            if (!redisStock.equals(mysqlStock)) {
                stringRedisTemplate.opsForValue().set(redisKey, String.valueOf(mysqlStock));
                System.out.println("库存不一致修复 → productId=" + productId + "，MySQL库存=" + mysqlStock + "，Redis库存=" + redisStock);
            }
        }
    }
}