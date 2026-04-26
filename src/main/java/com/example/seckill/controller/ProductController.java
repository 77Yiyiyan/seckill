package com.example.seckill.controller;

import com.example.seckill.common.Result;
import com.example.seckill.dto.ProductKillDto;
import com.example.seckill.entity.Product;
import com.example.seckill.service.ProductService;
import com.example.seckill.util.RateLimiter;
import org.springframework.web.bind.annotation.*;

/**
 * 商品控制器
 * 底层原理：@RestController = @Controller + @ResponseBody，返回JSON数据
 * 面试重点：控制器层的职责（参数接收、限流、结果返回），不处理业务逻辑
 */
@RestController
@RequestMapping("/product")
public class ProductController {

    private final ProductService productService;
    private final RateLimiter rateLimiter; // 注入限流工具

    // 限流规则常量：统一管理，便于维护
    private static final int SECKILL_LIMIT_MAX_COUNT = 1;       // 每秒最大请求数
    private static final int SECKILL_LIMIT_EXPIRE_SECONDS = 1;  // 时间窗口（秒）
    private static final String SECKILL_LIMIT_KEY_PREFIX = "product:user:"; // 限流Key前缀

    // 构造器注入
    public ProductController(ProductService productService, RateLimiter rateLimiter) {
        this.productService = productService;
        this.rateLimiter = rateLimiter;
    }

    // 1. 查询商品详情（优化入参校验和返回结果）
    @GetMapping("/{id}")
    public Result<Product> getProduct(@PathVariable Long id) {
        // 入参合法性校验
        if (id == null || id <= 0) {
            return Result.fail("商品ID必须为正整数");
        }

        Product product = productService.getProductById(id);
        if (product == null) {
            return Result.fail("商品不存在");
        }
        return Result.success("查询成功", product); // 统一返回格式
    }

    // 2. 商品库存预热接口（增加入参校验）
    @GetMapping("/preheat/{productId}")
    public Result<String> preheat(@PathVariable Long productId) {
        // 入参合法性校验
        if (productId == null || productId <= 0) {
            return Result.fail("商品ID必须为正整数");
        }

        productService.preheatProductStock(productId);
        return Result.success("商品库存预热成功");
    }

    // 3. 核心：高并发秒杀接口（修复+优化）
    @PostMapping("/seckill")
    public Result<String> seckill(@RequestBody ProductKillDto dto) {
        try {
            /**
             * 业务逻辑：
             * 1. 入参校验（基础合法性）
             * 2. 限流（每个用户1秒最多1次请求）
             * 3. 调用秒杀服务
             * 4. 返回结果
             * 底层原理：RateLimiter基于Redis的Lua脚本实现原子限流，防止恶意刷请求
             * 面试重点：限流的作用（保护后端服务）、限流的实现方式（计数器法+Lua原子操作）
             */
            // 第一步：入参校验（防止空指针和非法参数）
            if (dto == null) {
                return Result.fail("请求参数不能为空");
            }
            if (dto.getUserId() == null || dto.getUserId() <= 0) {
                return Result.fail("用户ID必须为正整数");
            }
            if (dto.getProductId() == null || dto.getProductId() <= 0) {
                return Result.fail("商品ID必须为正整数");
            }

            // 第二步：限流（用户维度，1秒1次）
            String limitKey = SECKILL_LIMIT_KEY_PREFIX + dto.getUserId();
            boolean allow = rateLimiter.allowRequest(limitKey, SECKILL_LIMIT_MAX_COUNT, SECKILL_LIMIT_EXPIRE_SECONDS);
            if (!allow) {
                return Result.fail("请求太频繁啦，1秒只能秒杀1次哦～");
            }

            // 第三步：调用秒杀服务
            Boolean success = productService.seckillProduct(dto.getUserId(), dto.getProductId());

            // 第四步：返回结果（更精准的提示）
            if (Boolean.TRUE.equals(success)) {
                return Result.success("秒杀成功！");
            } else {
                return Result.fail("秒杀失败：库存不足/已秒杀过/秒杀时间未到或已结束");
            }
        } catch (Exception e) {
            // 异常兜底（实际项目中建议接入日志框架如logback）
            System.err.println("秒杀接口异常：" + e.getMessage());
            return Result.fail("秒杀异常，请稍后重试");
        }
    }

    // 4. 重置库存（测试用，增加入参校验）
    @PostMapping("/reset/{id}")
    public Result<String> reset(@PathVariable Long id, @RequestParam Integer stock) {
        // 入参合法性校验
        if (id == null || id <= 0) {
            return Result.fail("商品ID必须为正整数");
        }
        if (stock == null || stock < 0) {
            return Result.fail("库存数量不能为负数");
        }

        productService.resetStock(id, stock);
        return Result.success("商品库存重置成功");
    }

    // 5. 旧版秒杀接口（保留，对比学习，后续可删除）
    @PostMapping("/seckill/old/{id}")
    public Result<String> seckillOld(@PathVariable Long id) {
        if (id == null || id <= 0) {
            return Result.fail("商品ID必须为正整数");
        }

        boolean success = productService.seckillDeductStock(id);
        return success ? Result.success("秒杀成功") : Result.fail("库存不足");
    }
}