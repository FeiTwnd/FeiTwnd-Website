package cc.feitwnd.service.visitor.impl;

import cc.feitwnd.constant.MessageConstant;
import cc.feitwnd.constant.VisitorCacheConstant;
import cc.feitwnd.entity.Visitors;
import cc.feitwnd.exception.BlockedException;
import cc.feitwnd.mapper.VisitorMapper;
import cc.feitwnd.service.visitor.BlockService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;

/**
 * 访客封禁与频率限制实现
 *
 * 访客身份以服务端签发的身份key（第一方Cookie）为准，指纹仅作为无Cookie时的兜底，
 * 避免"同一设备类型的所有人被一起封禁"或"封了一个身份却漏掉另一个"。
 */
@Service
@Slf4j
public class BlockServiceImpl implements BlockService {

    @Autowired
    private VisitorMapper visitorMapper;
    @Autowired
    private RedisTemplate redisTemplate;

    /**
     * 检查访客是否处于封禁状态
     * @param visitorKey 访客身份key（第一方Cookie），为空时按指纹兜底判断
     * @param fingerprint 访客指纹
     */
    public void checkIfBlocked(String visitorKey, String fingerprint) {
        if (StringUtils.hasText(visitorKey)) {
            if (Boolean.TRUE.equals(redisTemplate.hasKey(VisitorCacheConstant.BLOCKED_KEY + visitorKey))) {
                throw new BlockedException(MessageConstant.VISITOR_BLOCKED);
            }
            // 数据库为准，顺带处理封禁过期自动解封
            checkAndUnblockIfExpired(visitorMapper.findByVisitorKey(visitorKey), fingerprint);
            return;
        }

        // 无身份Cookie：该指纹下只要还有处于封禁期的访客，就按封禁处理
        if (Boolean.TRUE.equals(redisTemplate.hasKey(VisitorCacheConstant.BLOCKED_FP_KEY + fingerprint))) {
            throw new BlockedException(MessageConstant.VISITOR_BLOCKED);
        }
        Integer blockedCount = visitorMapper.countBlockedByFingerprint(fingerprint);
        if (blockedCount != null && blockedCount > 0) {
            redisTemplate.opsForValue().set(
                    VisitorCacheConstant.BLOCKED_FP_KEY + fingerprint, "1", 1, TimeUnit.DAYS);
            throw new BlockedException(MessageConstant.VISITOR_BLOCKED);
        }
    }

    /**
     * 检查请求频率，超限自动封禁
     * @param visitorKey 访客身份key（第一方Cookie），为空时按指纹兜底
     * @param fingerprint 访客指纹
     * @param ip 客户端IP
     */
    public void checkRateLimit(String visitorKey, String fingerprint, String ip) {
        // IP级别限制：每分钟60次
        String ipKey = VisitorCacheConstant.RATE_LIMIT_KEY + "ip:" + ip;
        Long ipCount = redisTemplate.opsForValue().increment(ipKey, 1);
        if (ipCount == 1) {
            redisTemplate.expire(ipKey, 1, TimeUnit.MINUTES);
        }
        if (ipCount > 60) {
            // 自动封禁
            blockVisitor(visitorKey, fingerprint);
            throw new BlockedException(MessageConstant.VISITOR_BLOCKED);
        }

        // 身份级别限制：每小时1000次（优先按身份key，无Cookie时按指纹）
        String identity = StringUtils.hasText(visitorKey) ? visitorKey : fingerprint;
        String identityKey = VisitorCacheConstant.RATE_LIMIT_KEY + "id:" + identity;
        Long identityCount = redisTemplate.opsForValue().increment(identityKey, 1);
        if (identityCount == 1) {
            redisTemplate.expire(identityKey, 1, TimeUnit.HOURS);
        }
        if (identityCount > 1000) {
            // 自动封禁
            blockVisitor(visitorKey, fingerprint);
            throw new BlockedException(MessageConstant.VISITOR_BLOCKED);
        }
    }

    /**
     * 封禁访客：优先按身份key定位记录，无Cookie时按指纹最近一次访问定位
     * @param visitorKey 访客身份key
     * @param fingerprint 访客指纹
     */
    private void blockVisitor(String visitorKey, String fingerprint) {
        Visitors visitor = StringUtils.hasText(visitorKey)
                ? visitorMapper.findByVisitorKey(visitorKey)
                : visitorMapper.findLatestByFingerprint(fingerprint);
        if (visitor == null) {
            return;
        }
        visitor.setIsBlocked(1);
        // 封1天
        visitor.setExpiresAt(LocalDateTime.now().plusDays(1));
        visitorMapper.updateById(visitor);

        String blockedKey = StringUtils.hasText(visitor.getVisitorKey())
                ? VisitorCacheConstant.BLOCKED_KEY + visitor.getVisitorKey()
                : VisitorCacheConstant.BLOCKED_FP_KEY + fingerprint;
        redisTemplate.opsForValue().set(blockedKey, "1", 1, TimeUnit.DAYS);
        log.warn("封禁访客: id={}, fingerprint={}", visitor.getId(), fingerprint);
    }

    /**
     * 封禁有效期判断：有效则写缓存并抛异常，已过期则自动解封
     * @param visitor 访客记录
     * @param fingerprint 访客指纹，用于日志
     */
    private void checkAndUnblockIfExpired(Visitors visitor, String fingerprint) {
        if (visitor == null || visitor.getIsBlocked() == null || visitor.getIsBlocked() != 1) {
            return;
        }
        if (visitor.getExpiresAt() == null || visitor.getExpiresAt().isAfter(LocalDateTime.now())) {
            // 封禁有效，更新Redis缓存
            String blockedKey = StringUtils.hasText(visitor.getVisitorKey())
                    ? VisitorCacheConstant.BLOCKED_KEY + visitor.getVisitorKey()
                    : VisitorCacheConstant.BLOCKED_FP_KEY + fingerprint;
            redisTemplate.opsForValue().set(blockedKey, "1", 1, TimeUnit.DAYS);
            throw new BlockedException(MessageConstant.VISITOR_BLOCKED);
        }
        // 封禁已过期，解除封禁
        log.info("【访客追踪】封禁过期自动解封: id={}, fingerprint={}, expiresAt={}",
                visitor.getId(), fingerprint, visitor.getExpiresAt());
        visitor.setIsBlocked(0);
        visitor.setExpiresAt(null);
        visitorMapper.updateById(visitor);
    }
}
