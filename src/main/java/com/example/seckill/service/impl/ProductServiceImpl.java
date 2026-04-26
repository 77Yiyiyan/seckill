package com.example.seckill.service.impl;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.seckill.entity.Product;
import com.example.seckill.entity.UserRecord;
import com.example.seckill.mapper.ProductMapper;
import com.example.seckill.service.ProductService;
import com.example.seckill.service.UserRecordService;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 商品服务实现类（秒杀核心逻辑）
 * 修复点说明：
 * 1. 调整秒杀逻辑顺序：先扣Redis库存，再做防重校验（避免无效拦截）
 * 2. 秒杀时直接查库获取商品，避免Redis缓存旧库存导致的逻辑错误
 * 3. 测试阶段改为同步执行MySQL操作，确保记录能即时写入
 * 4. 补充日志和异常兜底，提升代码健壮性
 */
@Service // 交给Spring容器管理，支持依赖注入
public class ProductServiceImpl extends ServiceImpl<ProductMapper, Product> implements ProductService {

    // ===================== 核心依赖注入 =====================
    // Redis字符串操作模板（SpringBoot自动配置，保证线程安全，适合高并发）
    private final StringRedisTemplate redisTemplate;
    // 用户秒杀记录服务（处理秒杀记录的增删查）
    private final UserRecordService userRecordService;
    // 异步线程池（生产环境用，测试阶段注释，保证数据即时写入）
    // 核心参数：10个核心线程，应对中小规模高并发（面试可提：根据服务器核数调整）
    private final ExecutorService asyncExecutor = Executors.newFixedThreadPool(10);

    // ===================== Redis Key常量（统一管理，避免硬编码） =====================
    /** 商品基础信息缓存Key：seckill:product:1 */
    private static final String PRODUCT_KEY = "seckill:product:";
    /** 商品秒杀库存Key（核心！真正的库存扣减基准）：seckill:product:stock:1 */
    private static final String PRODUCT_STOCK_KEY = "seckill:product:stock:";
    /** 库存空标记Key（拦截无效请求）：seckill:product:stock:empty:1 */
    private static final String PRODUCT_STOCK_EMPTY = "seckill:product:stock:empty:";
    /** 已秒杀用户Set Key（防重复秒杀）：seckill:product:1:users（%s为商品ID占位符） */
    private static final String PRODUCT_USER_KEY = "seckill:product:%s:users";

    // Lua脚本作用：把「查库存+扣库存+标记空库存」做成原子操作，避免并发下库存判断出错
    private static final String DECR_STOCK_LUA = """
            local stockKey = KEYS[1]
            local emptyKey = KEYS[2]
            local stock = tonumber(redis.call('get', stockKey))
            if not stock or stock <= 0 then
                redis.call('set', emptyKey, '1', 'EX', 3600)
                return -1
            end
            local remain = redis.call('decr', stockKey)
            if remain == 0 then
                redis.call('set', emptyKey, '1', 'EX', 3600)
            end
            return remain
            """;


    public ProductServiceImpl(StringRedisTemplate redisTemplate, UserRecordService userRecordService) {
        this.redisTemplate = redisTemplate;
        this.userRecordService = userRecordService;
    }

    // ===================== 1. 查询商品（缓存优先，原逻辑保留） =====================
    /**
     * 查询商品（缓存穿透/击穿防护）
     * 核心逻辑：先查Redis缓存 → 缓存未命中查MySQL → 查库成功后更新缓存
     * 面试考点：缓存预热、缓存过期时间（防止脏数据）、主键查询走索引
     * @param productId 商品ID
     * @return 商品信息
     */
    @Override
    public Product getProductById(Long productId) {
        // 拼接Redis缓存Key
        String key = PRODUCT_KEY + productId;
        // 1. 优先查Redis缓存（内存操作，速度比MySQL快10倍+）
        String json = redisTemplate.opsForValue().get(key);
        if (json != null) {
            // 缓存命中：直接反序列化为对象返回
            return JSON.parseObject(json, Product.class);
        }

        // 2. 缓存未命中：查MySQL（主键查询，走聚簇索引，性能最优）
        Product product = baseMapper.selectById(productId);
        if (product != null) {
            // 3. 查库成功：更新Redis缓存，设置30分钟过期（防止缓存脏数据）
            redisTemplate.opsForValue().set(key, JSON.toJSONString(product), 30, TimeUnit.MINUTES);
        }
        return product;
    }

    // ===================== 2. 旧版秒杀扣库存（保留，用于对比学习） =====================
    /**
     * 旧版秒杀扣库存（直接操作MySQL，高并发下性能差）
     * 核心逻辑：Redis判空 → MySQL乐观锁扣库存 → 更新Redis缓存
     * 面试考点：乐观锁防超卖、事务原子性
     * @param productId 商品ID
     * @return 秒杀是否成功
     */
    @Override
    @Transactional // 事务保证：扣库存要么成功，要么回滚
    public boolean seckillDeductStock(Long productId) {
        // 1. Redis快速拦截：库存空标记存在，直接返回失败（避免查库）
        if (redisTemplate.hasKey(PRODUCT_STOCK_EMPTY + productId)) {
            return false;
        }

        // 2. 查询商品（缓存优先）
        Product product = getProductById(productId);
        if (product == null || product.getStock() <= 0) {
            // 标记库存为空，1小时过期（后续请求直接拦截）
            redisTemplate.opsForValue().set(PRODUCT_STOCK_EMPTY + productId, "1", 1, TimeUnit.HOURS);
            return false;
        }

        // 3. MySQL乐观锁扣库存（version版本号，防超卖核心）
        // 只有version匹配时才扣减，避免并发更新覆盖
        int rows = baseMapper.deductStock(productId, product.getVersion());
        if (rows == 0) {
            // 扣库存失败（并发冲突）
            return false;
        }

        // 4. 更新Redis缓存，保证数据一致性
        product.setStock(product.getStock() - 1);
        redisTemplate.opsForValue().set(PRODUCT_KEY + productId, JSON.toJSONString(product));
        return true;
    }

    // ===================== 3. 重置库存（测试专用，清空所有缓存+数据库） =====================
    /**
     * 重置商品库存（测试/重置场景用）
     * 核心逻辑：更新MySQL库存 → 清空Redis所有相关缓存，保证数据一致
     * @param productId 商品ID
     * @param stock 重置后的库存数
     */
    @Override
    public void resetStock(Long productId, Integer stock) {
        // 1. 更新MySQL库存
        Product p = new Product();
        p.setId(productId);
        p.setStock(stock);
        p.setUpdateTime(new Date());
        updateById(p);

        // 2. 清空Redis所有相关缓存（关键！避免旧数据干扰测试）
        redisTemplate.delete(PRODUCT_KEY + productId); // 商品基础信息
        redisTemplate.delete(PRODUCT_STOCK_EMPTY + productId); // 库存空标记
        redisTemplate.delete(PRODUCT_STOCK_KEY + productId); // 秒杀库存
        redisTemplate.delete(String.format(PRODUCT_USER_KEY, productId)); // 已秒杀用户Set
        System.out.println("库存重置完成：商品ID=" + productId + "，重置库存=" + stock);
    }

    // ===================== 4. 商品库存预热（秒杀前加载库存到Redis） =====================
    /**
     * 库存预热（秒杀核心优化点）
     * 核心逻辑：秒杀开始前，把MySQL库存加载到Redis，避免高并发打MySQL
     * 面试考点：为什么预热？→ Redis扛高并发，MySQL扛不住瞬时流量
     * @param productId 商品ID
     */
    @Override
    public void preheatProductStock(Long productId) {
        // 1. 查MySQL获取最新库存（主键查询，性能最优）
        Product product = baseMapper.selectById(productId);
        if (product == null) {
            System.out.println("库存预热失败：商品ID=" + productId + "不存在");
            return;
        }

        // 2. 把库存写入Redis（覆盖旧值，保证预热后库存准确）
        String stockKey = PRODUCT_STOCK_KEY + productId;
        redisTemplate.opsForValue().set(stockKey, String.valueOf(product.getStock()));

        // 3. 清空库存空标记和已秒杀用户（避免历史数据干扰）
        redisTemplate.delete(PRODUCT_STOCK_EMPTY + productId);
        redisTemplate.delete(String.format(PRODUCT_USER_KEY, productId));

        System.out.println("库存预热成功：商品ID=" + productId + "，Redis库存=" + product.getStock());
    }

    // ===================== 5. 秒杀时间校验（拦截非秒杀时段请求） =====================
    /**
     * 校验当前时间是否在秒杀时段内
     * 核心逻辑：Date.compareTo() 比较时间戳，避免字符串解析的性能损耗
     * 面试考点：为什么校验时间？→ 减少无效请求，降低系统负载
     * @param product 商品信息（包含秒杀开始/结束时间）
     * @return true=在秒杀时段内，false=不在
     */
    @Override
    public boolean checkSeckillTime(Product product) {
        Date now = new Date();
        // 秒杀未开始：当前时间 < 开始时间
        if (now.compareTo(product.getSeckillStartTime()) < 0) {
            System.out.println("秒杀未开始：当前时间=" + now + "，开始时间=" + product.getSeckillStartTime());
            return false;
        }
        // 秒杀已结束：当前时间 > 结束时间
        if (now.compareTo(product.getSeckillEndTime()) > 0) {
            System.out.println("秒杀已结束：当前时间=" + now + "，结束时间=" + product.getSeckillEndTime());
            return false;
        }
        // 秒杀进行中
        return true;
    }

    // ===================== 6. 核心：高并发秒杀商品（修复后） =====================
    /**
     * 高并发秒杀核心方法（修复后）
     * 核心优化点：
     * 1. 逻辑顺序调整：先扣Redis库存 → 再防重校验（避免无效拦截）
     * 2. 直接查库获取商品，避免Redis缓存旧库存导致的逻辑错误
     * 3. 测试阶段同步执行MySQL操作，确保记录即时写入
     * 4. 补充库存回滚逻辑，避免Redis库存为负
     * 面试考点：Redis原子操作、防超卖、防重复、异步解耦、数据一致性
     * @param userId 用户ID
     * @param productId 商品ID
     * @return true=秒杀成功，false=秒杀失败
     */
    @Override
    public Boolean seckillProduct(Long userId, Long productId) {
        // ===== 第一步：基础参数校验（前置拦截无效请求） =====
        if (userId == null || productId == null) {
            System.out.println("秒杀失败：用户ID/商品ID为空 → userId=" + userId + "，productId=" + productId);
            return false;
        }

        // ===== 第二步：核心逻辑（调整顺序！先扣库存，再判重） =====
        // 1. 直接查MySQL获取商品（避免Redis缓存旧库存，修复核心问题）
        Product product = baseMapper.selectById(productId);
        if (product == null) {
            System.out.println("秒杀失败：商品不存在 → productId=" + productId);
            return false;
        }

        // 2. 校验秒杀时间（拦截非秒杀时段请求）
        if (!checkSeckillTime(product)) {
            System.out.println("秒杀失败：非秒杀时段 → productId=" + productId);
            return false;
        }

        // ========== 修复点2：替换Redis扣库存逻辑为Lua脚本 ==========
        // 原逻辑：单独decrement，并发下可能出现「库存已为0但还能扣」的情况
        // 新逻辑：Lua脚本原子执行「查库存+扣库存+标记空库存」
        String stockKey = PRODUCT_STOCK_KEY + productId;
        String emptyKey = PRODUCT_STOCK_EMPTY + productId;
        Long remainStock = redisTemplate.execute(
                new DefaultRedisScript<>(DECR_STOCK_LUA, Long.class),
                Arrays.asList(stockKey, emptyKey)
        );
        if (remainStock == null || remainStock < 0) {
            System.out.println("秒杀失败：库存不足 → productId=" + productId);
            return false;
        }

        // 4. 防重复秒杀（只有扣到库存的请求，才需要判重，修复核心问题）
        String userKey = String.format(PRODUCT_USER_KEY, productId);
        Boolean hasSeckilled = redisTemplate.opsForSet().isMember(userKey, userId.toString());
        if (Boolean.TRUE.equals(hasSeckilled)) {
            redisTemplate.opsForValue().increment(stockKey); // 回滚库存（关键！避免库存浪费）
            System.out.println("秒杀失败：用户已秒杀过→ 回滚Redis库存  → userId=" + userId + "，productId=" + productId);
            return false;
        }

        // MySQL操作（同步执行，测试阶段保证数据一致性）
        try {
            doMysqlSeckillOperation(userId, productId, product);
        } catch (Exception e) {
            // ========== 修复点4：MySQL操作异常时回滚Redis库存 ==========
            redisTemplate.opsForValue().increment(stockKey);
            System.err.println("秒杀失败：MySQL操作异常 → 回滚Redis库存 → userId=" + userId + "，productId=" + productId + "，异常=" + e.getMessage());
            return false;
        }

        // ===== 第四步：标记用户已秒杀（Redis Set，不可重复） =====
        redisTemplate.opsForSet().add(userKey, userId.toString());

        // ===== 第五步：更新Redis商品缓存 =====
        product.setStock(product.getStock() - 1);
        redisTemplate.opsForValue().set(PRODUCT_KEY + productId, JSON.toJSONString(product), 30, TimeUnit.MINUTES);

        // ===== 第六步：返回秒杀成功 =====
        System.out.println("秒杀成功 → userId=" + userId + "，productId=" + productId + "，剩余库存=" + remainStock);
        return true;
    }

    // ===================== 7. MySQL秒杀操作（事务保证原子性） =====================
    /**
     * 数据库层秒杀操作（扣库存+插记录）
     * 核心逻辑：双重防重 → 乐观锁扣库存 → 插入秒杀记录
     * 面试考点：事务原子性、乐观锁、双重校验（Redis+MySQL）保证数据一致性
     * @param userId 用户ID
     * @param productId 商品ID
     * @param product 商品信息
     */
    @Transactional(rollbackFor = Exception.class) // 异常时回滚，保证原子性
    public void doMysqlSeckillOperation(Long userId, Long productId, Product product) {
        String stockKey = PRODUCT_STOCK_KEY + productId;
        try {
            // 1. 双重防重
            UserRecord record = userRecordService.getProductRecord(userId, productId);
            if (record != null) {
                // ========== 修复点5：MySQL防重命中回滚Redis ==========
                redisTemplate.opsForValue().increment(stockKey);
                System.out.println("MySQL防重拦截：用户已秒杀 → 回滚Redis库存 → userId=" + userId + "，productId=" + productId);
                return;
            }

            // ========== 修复点6：乐观锁扣库存增加重试机制 ==========
            // 原逻辑：版本号冲突直接失败 → 导致Redis扣了MySQL没扣
            // 新逻辑：最多重试3次，减少版本号冲突失败概率
            int retryCount = 3;
            int rows = 0;
            Product latestProduct = product;
            while (retryCount > 0) {
                rows = baseMapper.deductStock(productId, latestProduct.getVersion());
                if (rows > 0) {
                    break;
                }
                // 重新查询最新商品信息
                latestProduct = baseMapper.selectById(productId);
                if (latestProduct == null || latestProduct.getStock() <= 0) {
                    break;
                }
                retryCount--;
            }

            if (rows == 0) {
                // ========== 修复点7：版本号冲突回滚Redis ==========
                redisTemplate.opsForValue().increment(stockKey);
                System.out.println("MySQL扣库存失败：版本号冲突 → 回滚Redis库存 → userId=" + userId + "，productId=" + productId);
                return;
            }

            // 插入秒杀记录
            userRecordService.addProductRecord(userId, productId);

            System.out.println("MySQL操作成功 → userId=" + userId + "，productId=" + productId + "，扣减后库存=" + (latestProduct.getStock() - 1));
        } catch (Exception e) {
            // ========== 修复点8：MySQL异常回滚Redis + 抛事务异常 ==========
            redisTemplate.opsForValue().increment(stockKey);
            System.err.println("MySQL秒杀操作异常 → 回滚Redis库存 → userId=" + userId + "，productId=" + productId + "，异常=" + e.getMessage());
            throw e; // 触发事务回滚
        }
    }
}