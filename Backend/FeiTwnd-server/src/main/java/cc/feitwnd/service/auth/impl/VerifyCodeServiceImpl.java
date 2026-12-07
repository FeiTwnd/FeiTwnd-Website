package cc.feitwnd.service.auth.impl;

import cc.feitwnd.service.auth.VerifyCodeService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.concurrent.TimeUnit;

/**
 * 验证码服务实现
 *
 * 所有状态（验证码、发送频率、尝试次数、锁定）都按账号维度隔离：
 * 之前用全局 key，导致 A 账号能消费 B 账号的验证码，任何人连续输错 5 次还能把全体管理员锁死半小时。
 */
@Slf4j
@Service
public class VerifyCodeServiceImpl implements VerifyCodeService {

    // Redis key 前缀（实际 key 为 prefix:account）
    private static final String KEY_VERIFY_CODE = "verify_code:";
    private static final String KEY_RATE_LIMIT = "rate_limit:";
    private static final String KEY_ATTEMPT_COUNT = "attempt_count:";
    private static final String KEY_LOCK = "lock:";
    private static final String KEY_HOURLY_COUNT = "verify_code_hourly:";

    // 时间常量
    private static final int RATE_LIMIT_SECONDS = 60; // 发送频率限制60秒
    private static final int CODE_TTL_MINUTES = 5;    // 验证码有效期5分钟
    private static final int MAX_ATTEMPTS = 5;        // 最大尝试次数
    private static final int LOCK_MINUTES = 30;       // 锁定30分钟
    private static final int MAX_SENDS_PER_HOUR = 10; // 每账号每小时最多发送次数，防止消耗邮件额度

    /** 验证码使用安全随机数，避免被推算 */
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @Autowired
    @Qualifier("redisTemplate")
    private RedisTemplate redis;

    // 生成验证码
    public String generateCode() {
        return String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
    }

    // 保存验证码并设置发送频率
    public void saveCode(String account, String code) {
        String key = normalize(account);
        // 保存验证码
        redis.opsForValue().set(KEY_VERIFY_CODE + key, code, CODE_TTL_MINUTES, TimeUnit.MINUTES);
        // 设置发送频率限制
        redis.opsForValue().set(KEY_RATE_LIMIT + key, "1", RATE_LIMIT_SECONDS, TimeUnit.SECONDS);
        // 记录本小时发送次数
        Long sends = redis.opsForValue().increment(KEY_HOURLY_COUNT + key, 1L);
        if (sends != null && sends == 1L) {
            redis.expire(KEY_HOURLY_COUNT + key, 1, TimeUnit.HOURS);
        }
        // 新验证码重置尝试次数，但不解除锁定：锁定必须等其自然过期，防止用"重新发码"绕过锁定
        redis.delete(KEY_ATTEMPT_COUNT + key);
    }

    // 邮箱是否可以发送验证码（锁定检查+60秒冷却+每小时上限）
    public boolean canSendCode(String account) {
        String key = normalize(account);
        if (isLocked(key)) {
            return false;
        }
        if (redis.opsForValue().get(KEY_RATE_LIMIT + key) != null) {
            return false;
        }
        Object sends = redis.opsForValue().get(KEY_HOURLY_COUNT + key);
        return !(sends instanceof Number) || ((Number) sends).longValue() < MAX_SENDS_PER_HOUR;
    }

    // 获取剩余验证码冷却时间(秒)
    public Long getRemainingCooldown(String account) {
        Long ttl = redis.getExpire(KEY_RATE_LIMIT + normalize(account), TimeUnit.SECONDS);
        return ttl != null ? Math.max(ttl, 0) : 0;
    }

    // 是否被锁定
    public boolean isLocked(String account) {
        return Boolean.TRUE.equals(redis.hasKey(KEY_LOCK + normalize(account)));
    }

    // 获取锁定剩余时间（分钟）
    public Long getLockRemainingMinutes(String account) {
        Long ttl = redis.getExpire(KEY_LOCK + normalize(account), TimeUnit.MINUTES);
        return ttl != null ? Math.max(ttl, 0) : 0;
    }

    // 是否允许尝试验证
    public boolean canAttempt(String account) {
        return !isLocked(account);
    }

    // 验证验证码
    public boolean verifyCode(String account, String code) {
        if (code == null || code.trim().isEmpty()) {
            return false;
        }
        String key = normalize(account);
        // 检查是否被锁定
        if (isLocked(key)) {
            return false;
        }

        // 检查验证码是否存在
        String savedCode = (String) redis.opsForValue().get(KEY_VERIFY_CODE + key);
        if (savedCode == null) {
            // 验证失败，记录尝试
            recordFailedAttempt(key);
            return false;
        }

        // 验证
        boolean success = savedCode.equals(code.trim());

        if (success) {
            // 验证成功
            clearAll(key);
            return true;
        } else {
            // 验证失败，记录尝试
            recordFailedAttempt(key);
            return false;
        }
    }

    // 记录失败尝试
    private void recordFailedAttempt(String account) {
        // 增加失败计数
        Long attemptCount = redis.opsForValue().increment(KEY_ATTEMPT_COUNT + account, 1L);
        if (attemptCount == null) {
            attemptCount = 1L;
        }

        // 首次失败时设置过期时间：跟随验证码剩余有效期；
        // 没有已发送的验证码时（getExpire 返回 -2 或 null）退回验证码完整有效期，
        // 否则计数永不过期，锁定解除后再错一次就会被立即重新锁定
        Long countTtl = redis.getExpire(KEY_ATTEMPT_COUNT + account, TimeUnit.SECONDS);
        if (attemptCount == 1 || countTtl == null || countTtl < 0) {
            Long codeTtl = redis.getExpire(KEY_VERIFY_CODE + account, TimeUnit.SECONDS);
            long ttlSeconds = (codeTtl != null && codeTtl > 0) ? codeTtl : CODE_TTL_MINUTES * 60L;
            redis.expire(KEY_ATTEMPT_COUNT + account, ttlSeconds, TimeUnit.SECONDS);
        }

        // 达到最大尝试次数，锁定该账号
        if (attemptCount >= MAX_ATTEMPTS) {
            redis.opsForValue().set(KEY_LOCK + account, "1", LOCK_MINUTES, TimeUnit.MINUTES);
            log.warn("验证码连续错误达上限，账号已锁定 {} 分钟: account={}", LOCK_MINUTES, account);
        }
    }

    // 获取当前尝试次数
    private Long getAttemptCount(String account) {
        try {
            Object value = redis.opsForValue().get(KEY_ATTEMPT_COUNT + account);
            if (value instanceof Number) {
                return ((Number) value).longValue();
            }
            return 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    // 获取剩余尝试次数
    public Long getRemainingAttempts(String account) {
        String key = normalize(account);
        if (isLocked(key)) {
            return 0L;
        }
        return Math.max(MAX_ATTEMPTS - getAttemptCount(key), 0);
    }

    // 重置状态
    private void clearAll(String account) {
        redis.delete(KEY_VERIFY_CODE + account);
        redis.delete(KEY_RATE_LIMIT + account);
        redis.delete(KEY_ATTEMPT_COUNT + account);
    }

    /**
     * 账号为空时退回固定桶，避免生成 "xxx:" 这样的空维度 key 造成互相覆盖
     * @param account 账号
     * @return 规范化后的账号
     */
    private String normalize(String account) {
        return StringUtils.isBlank(account) ? "anonymous" : account.trim();
    }
}
