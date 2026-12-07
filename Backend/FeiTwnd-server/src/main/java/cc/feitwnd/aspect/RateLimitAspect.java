package cc.feitwnd.aspect;

import cc.feitwnd.annotation.RateLimit;
import cc.feitwnd.config.RateLimitConfiguration;
import cc.feitwnd.context.BaseContext;
import cc.feitwnd.exception.RateLimitException;
import cc.feitwnd.utils.IpUtil;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;

/**
 * 限流切面，处理 @RateLimit 注解
 * 基于Bucket4j令牌桶算法实现接口级限流
 */
@Aspect
@Component
@Slf4j
public class RateLimitAspect {

    @Autowired
    private RateLimitConfiguration rateLimitConfig;

    /**
     * 环绕通知：拦截带有 @RateLimit 注解的方法
     */
    @Around("@annotation(rateLimit)")
    public Object around(ProceedingJoinPoint joinPoint, RateLimit rateLimit) throws Throwable {
        String key = buildRateLimitKey(joinPoint, rateLimit);
        Duration duration = Duration.of(rateLimit.timeWindow(), rateLimit.timeUnit().toChronoUnit());

        boolean allowed = rateLimitConfig.tryConsume(
                key,
                rateLimit.burstCapacity(),
                Math.max(1, rateLimit.tokens()),
                duration
        );

        if (allowed) {
            return joinPoint.proceed();
        } else {
            log.warn("限流触发: key={}, type={}, message={}", key, rateLimit.type(), rateLimit.message());
            // 429：请求过快，与 403 封禁区分
            throw new RateLimitException(rateLimit.message());
        }
    }

    /**
     * 构建限流Key
     */
    private String buildRateLimitKey(ProceedingJoinPoint joinPoint, RateLimit rateLimit) {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        // 用全限定类名：home/blog/cv 下存在同名 VisitorController，简单类名会让三端共用一个桶
        String className = signature.getDeclaringType().getName();
        String methodName = signature.getMethod().getName();
        String endpointKey = className + "." + methodName;

        StringBuilder key = new StringBuilder("rate_limit:");

        switch (rateLimit.type()) {
            case IP:
                String ip = getClientIp();
                key.append("ip:").append(endpointKey).append(":").append(ip);
                break;

            case ENDPOINT:
                key.append("endpoint:").append(endpointKey);
                break;

            case USER:
                // 已登录场景按用户维度限流；未取到用户时退回 IP，避免所有未登录请求挤进同一个桶
                Long userId = BaseContext.getCurrentId();
                if (userId != null) {
                    key.append("user:").append(endpointKey).append(":").append(userId);
                } else {
                    key.append("ip:").append(endpointKey).append(":").append(getClientIp());
                }
                break;

            case GLOBAL:
                key.append("global");
                break;

            default:
                throw new IllegalArgumentException("不支持的限流类型: " + rateLimit.type());
        }

        return key.toString();
    }

    /**
     * 获取客户端IP地址
     */
    private String getClientIp() {
        ServletRequestAttributes attributes =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            HttpServletRequest request = attributes.getRequest();
            return IpUtil.getClientIp(request);
        }
        return "unknown";
    }
}
