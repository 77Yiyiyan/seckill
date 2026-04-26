package com.example.seckill.mapper;

import com.example.seckill.entity.UserRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Insert;
 // 告诉Spring这是操作数据库的接口
public interface UserRecordMapper {

    // 查询：这个用户 有没有领过 这张券
    @Select("select * from user_record where user_id = #{userId} and coupon_id = #{couponId}")
    UserRecord selectByUserAndCoupon(@Param("userId") Long userId, @Param("couponId") Long couponId);

    // 插入优惠券记录
    @Insert("insert into user_record(user_id, coupon_id, create_time) " +
            "values(#{userId}, #{couponId}, now())")
    int insertCouponRecord(
            @Param("userId") Long userId,
            @Param("couponId") Long couponId
    );

    // 查商品是否秒杀过
    @Select("select * from user_record where user_id = #{userId} and product_id = #{productId}")
    UserRecord selectByUserAndProduct(
            @Param("userId") Long userId,
            @Param("productId") Long productId
    );

    // 插入商品记录
    @Insert("insert into user_record(user_id, product_id, create_time) " +
            "values(#{userId}, #{productId}, now())")
    int insertProductRecord(
            @Param("userId") Long userId,
            @Param("productId") Long productId
    );

}