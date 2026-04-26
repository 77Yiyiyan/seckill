package com.example.seckill.util;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.concurrent.TimeUnit;

@Component
public class RateLimiter {

    // 统一管理Redis Key前缀，避免硬编码分散
    private static final String RATE_LIMIT_KEY_PREFIX = "rate:limit:";
    private final StringRedisTemplate stringRedisTemplate;

    // 构造器注入
    public RateLimiter(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    /**
     * 限流方法：每个key（比如用户ID）在指定时间内最多请求maxCount次
     * 修复原子性问题：使用Lua脚本保证「计数+过期时间」原子性，高并发下更稳定
     * @param key 限流维度（比如"user:1001"）
     * @param maxCount 最大请求次数
     * @param expireSeconds 时间窗口（秒）
     * @return true=允许请求，false=限流
     */
    public boolean allowRequest(String key, int maxCount, int expireSeconds) {
        String redisKey = RATE_LIMIT_KEY_PREFIX + key;

        // Lua脚本：原子执行 计数+过期时间设置，避免并发问题
        String luaScript = """
                local count = redis.call('incr', KEYS[1])
                if count == 1 then
                    redis.call('expire', KEYS[1], ARGV[2])
                end
                if count > tonumber(ARGV[1]) then
                    return 0
                end
                return 1
                """;

        // 执行Lua脚本
        Long result = stringRedisTemplate.execute(
                new org.springframework.data.redis.core.script.DefaultRedisScript<>(luaScript, Long.class),
                Collections.singletonList(redisKey),
                String.valueOf(maxCount),
                String.valueOf(expireSeconds)
        );

        // 防止脚本执行异常导致null
        return result != null && result == 1;
    }
}