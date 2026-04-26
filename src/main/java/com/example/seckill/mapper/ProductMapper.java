package com.example.seckill.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.seckill.entity.Product;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;
import org.springframework.stereotype.Repository;

/**
 * 商品Mapper（基于MyBatis-Plus，简化CRUD）
 */
@Repository
public interface ProductMapper extends BaseMapper<Product> {

    /**
     * 秒杀库存扣减（乐观锁防超卖）
     * @param productId 商品ID
     * @param version 版本号（乐观锁）
     * @return 影响行数：1=扣减成功 0=扣减失败
     */
    @Update("UPDATE product SET stock = stock - 1, version = version + 1, update_time = NOW() WHERE id = #{productId} AND stock > 0 AND version = #{version}")
    int deductStock(@Param("productId") Long productId, @Param("version") Integer version);
}