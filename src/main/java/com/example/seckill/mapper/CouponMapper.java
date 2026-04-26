package com.example.seckill.mapper;

import com.example.seckill.entity.Coupon;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface CouponMapper {
    @Select("select * from coupon where id = #{id}")
    Coupon selectById(Long id);

    @Update("update coupon set left_num = left_num - 1 where id = #{id} and left_num > 0")
    int reduceStock(Long id);
}
