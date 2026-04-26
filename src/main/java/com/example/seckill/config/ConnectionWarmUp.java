package com.example.seckill.config; // 这里要和你项目的根包一致，别抄错！

import org.springframework.boot.CommandLineRunner;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component // 这个注解必须加，让Spring识别这个类
public class ConnectionWarmUp implements CommandLineRunner {

    // 注入操作MySQL的JdbcTemplate和操作Redis的StringRedisTemplate
    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate stringRedisTemplate;

    // 构造器注入（Spring会自动把两个工具类传进来）
    public ConnectionWarmUp(JdbcTemplate jdbcTemplate, StringRedisTemplate stringRedisTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    // 项目启动后自动执行这个方法，预热连接
    @Override
    public void run(String... args) throws Exception {
        // 1. 预热MySQL连接：执行一个最简单的查询（只查数字1，无性能消耗）
        jdbcTemplate.queryForObject("SELECT 1", Integer.class);
        System.out.println("✅ MySQL连接预热完成（首次调用接口不会再慢啦）");

        // 2. 预热Redis连接：存一个测试值再删掉（无性能消耗）
        stringRedisTemplate.opsForValue().set("warmup:test", "ok");
        stringRedisTemplate.delete("warmup:test");
        System.out.println("✅ Redis连接预热完成（首次调用接口不会再慢啦）");
    }
}