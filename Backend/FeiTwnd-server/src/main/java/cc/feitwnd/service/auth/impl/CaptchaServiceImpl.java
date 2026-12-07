package cc.feitwnd.service.auth.impl;

import cc.feitwnd.service.auth.CaptchaService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * 算术验证码服务实现：答案存 Redis 并设置过期时间
 * <p>
 * 之前存在进程内 Map 里且生成接口不限流，只在超过 1000 条时整表清空：
 * 刷生成接口既能占满内存，又会让正常用户手上的验证码一起失效。
 * 改为 Redis 后每条独立过期，互不影响，服务重启也不丢。
 */
@Service
public class CaptchaServiceImpl implements CaptchaService {

    private static final String KEY_CAPTCHA = "captcha:";
    /** 验证码有效期：足够访客写完一条评论 */
    private static final int CAPTCHA_TTL_MINUTES = 10;
    /** captchaId 格式：32 位十六进制，拒绝任意字符串拼进 Redis key */
    private static final Pattern ID_PATTERN = Pattern.compile("^[0-9a-f]{32}$");

    @Autowired
    @Qualifier("redisTemplate")
    private RedisTemplate redisTemplate;

    @Override
    public void put(String captchaId, int result) {
        redisTemplate.opsForValue().set(KEY_CAPTCHA + captchaId, result, CAPTCHA_TTL_MINUTES, TimeUnit.MINUTES);
    }

    @Override
    public boolean verify(String captchaId, int answer) {
        if (!StringUtils.hasText(captchaId) || !ID_PATTERN.matcher(captchaId).matches()) {
            return false;
        }
        // 取出即删除，保证一次性使用
        Object expected = redisTemplate.opsForValue().getAndDelete(KEY_CAPTCHA + captchaId);
        return expected instanceof Number && ((Number) expected).intValue() == answer;
    }
}
