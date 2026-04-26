package com.example.seckill.controller;

import com.example.seckill.common.Result;
import com.example.seckill.dto.CouponReceiveDto;
import com.example.seckill.service.CouponService;
import com.example.seckill.util.RateLimiter;
import org.springframework.web.bind.annotation.*;


@RestController
public class CouponController {
    private final CouponService couponService;
    private final RateLimiter rateLimiter;

    public CouponController(CouponService couponService, RateLimiter rateLimiter) {
        this.couponService = couponService;
        this.rateLimiter = rateLimiter;
    }

    @GetMapping("/test")
    public String test() {
        return "项目启动成功";
    }

    /**
     * @RequestBody 接受前端传的JSON格式参数
     * CouponReceiveDto dto
     * 把UserId，CouponId封装成一个对象，代码更干净、规范、好维护
     */

    // 新增：优惠券库存预热接口（浏览器访问 http://localhost:8080/coupon/preheat/1 就能预热ID=1的优惠券）
    @GetMapping("/coupon/preheat/{couponId}")
    public Result<String> preheat(@PathVariable Long couponId) {
        couponService.preheatCouponStock(couponId);
        return Result.success("优惠券库存预热成功");
    }

    @PostMapping("/coupon/receive")
    public Result<Integer> receive(@RequestBody CouponReceiveDto dto) {
        // 限流规则：每个用户1秒最多1次请求
        String limitKey = "user:" + dto.getUserId();
        boolean allow = rateLimiter.allowRequest(limitKey, 1, 1);
        if (!allow) {
            return Result.fail("请求太频繁啦，1秒只能领1次哦～");
        }

        Integer leftNum = couponService.receiveCoupon(dto.getUserId(), dto.getCouponId());

        if (leftNum != null) {
            // 成功：返回 200 + 提示 + 剩余库存
            return Result.success("领取成功", leftNum);
        } else {
            // 失败：返回 500 + 提示
            return Result.fail("领取失败：已领过/库存不足");
        }
    }
}
