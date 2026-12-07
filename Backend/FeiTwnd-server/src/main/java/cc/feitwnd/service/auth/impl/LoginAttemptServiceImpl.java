package cc.feitwnd.service.auth.impl;

import cc.feitwnd.service.auth.LoginAttemptService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * 登录失败计数与锁定服务实现，状态全部存 Redis，服务重启不丢失
 */
@Slf4j
@Service
public class LoginAttemptServiceImpl implements LoginAttemptService {

    /** 账号+IP 失败计数，key 为 prefix:账号:IP */
    private static final String KEY_FAIL = "login_fail:";
    /** 账号+IP 锁定标记 */
    private static final String KEY_LOCK = "login_lock:";
    /** 账号全局失败计数（只用于告警） */
    private static final String KEY_FAIL_GLOBAL = "login_fail_global:";

    /** 统计窗口：15 分钟内连续失败 */
    private static final int FAIL_WINDOW_MINUTES = 15;
    /** 账号+IP 最大失败次数 */
    private static final int MAX_FAILURES = 5;
    /** 锁定时长 */
    private static final int LOCK_MINUTES = 30;
    /** 账号全局告警窗口与阈值：1 小时内来自所有来源的失败次数 */
    private static final int GLOBAL_WINDOW_MINUTES = 60;
    private static final int GLOBAL_ALERT_THRESHOLD = 30;

    @Autowired
    @Qualifier("redisTemplate")
    private RedisTemplate redis;

    @Override
    public boolean isLocked(String username, String ip) {
        return Boolean.TRUE.equals(redis.hasKey(KEY_LOCK + scope(username, ip)));
    }

    @Override
    public long getLockRemainingMinutes(String username, String ip) {
        Long ttl = redis.getExpire(KEY_LOCK + scope(username, ip), TimeUnit.SECONDS);
        if (ttl == null || ttl <= 0) {
            return 0;
        }
        // 向上取整，避免剩余 59 秒时提示"0分钟"
        return (ttl + 59) / 60;
    }

    @Override
    public void recordFailure(String username, String ip) {
        String scope = scope(username, ip);
        Long count = increment(KEY_FAIL + scope, FAIL_WINDOW_MINUTES);
        if (count >= MAX_FAILURES) {
            redis.opsForValue().set(KEY_LOCK + scope, "1", LOCK_MINUTES, TimeUnit.MINUTES);
            redis.delete(KEY_FAIL + scope);
            log.warn("登录连续失败达上限，已锁定 {} 分钟: username={}, ip={}", LOCK_MINUTES, normalize(username), ip);
        }

        Long globalCount = increment(KEY_FAIL_GLOBAL + normalize(username), GLOBAL_WINDOW_MINUTES);
        // 只在恰好跨过阈值时告警一次，避免持续攻击时刷屏
        if (globalCount == GLOBAL_ALERT_THRESHOLD) {
            log.warn("账号 1 小时内登录失败已达 {} 次，疑似分布式暴力破解: username={}",
                    GLOBAL_ALERT_THRESHOLD, normalize(username));
        }
    }

    @Override
    public void clearFailures(String username, String ip) {
        redis.delete(KEY_FAIL + scope(username, ip));
    }

    /**
     * 计数加一；首次创建时设置窗口过期时间
     * <p>
     * 每次都检查 TTL：若 key 因异常缺失过期时间（getExpire 返回 -1），补上窗口，防止计数永久累积
     * @param key Redis key
     * @param windowMinutes 窗口分钟数
     * @return 当前计数
     */
    private Long increment(String key, int windowMinutes) {
        Long count = redis.opsForValue().increment(key, 1L);
        if (count == null) {
            count = 1L;
        }
        Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
        if (count == 1L || ttl == null || ttl < 0) {
            redis.expire(key, windowMinutes, TimeUnit.MINUTES);
        }
        return count;
    }

    private String scope(String username, String ip) {
        return normalize(username) + ":" + (StringUtils.isBlank(ip) ? "unknown" : ip);
    }

    private String normalize(String username) {
        return StringUtils.isBlank(username) ? "anonymous" : username.trim();
    }
}
