package cc.feitwnd.properties;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * JWT 令牌配置
 *
 * JWT 签名密钥同时用于管理端令牌与访客令牌，一旦沿用文档/模板里的示例值，
 * 任何人都能离线伪造管理员或访客身份，因此启动时必须校验。
 */
@Component
@ConfigurationProperties(prefix = "feitwnd.jwt")
@Data
@Slf4j
public class JwtProperties {

    /** 文档、配置模板与 compose 默认值中出现过的示例密钥，必须拒绝启动 */
    private static final String[] PLACEHOLDER_SECRETS = {
            "your-jwt-secret-key-here",
            "your-jwt-secret-key-change-in-production"
    };

    /**
     * jwt令牌相关配置
     */
    private String secretKey;
    private Long ttl;
    private String tokenName;

    /**
     * 启动期校验密钥：示例值直接拒绝启动，过短给出告警
     */
    @PostConstruct
    public void validateSecretKey() {
        String key = secretKey == null ? "" : secretKey.trim();
        for (String placeholder : PLACEHOLDER_SECRETS) {
            if (placeholder.equalsIgnoreCase(key)) {
                throw new IllegalStateException(
                        "feitwnd.jwt.secret-key 仍是配置模板中的示例值，请在配置或环境变量中设置随机密钥后再启动");
            }
        }
        if (key.length() < 32) {
            log.warn("feitwnd.jwt.secret-key 长度不足 32 字符（当前 {}），建议改用随机长密钥", key.length());
        }
    }
}
