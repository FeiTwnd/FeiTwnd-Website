package cc.feitwnd.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 跨域配置
 *
 * 默认留空表示不开启跨域：本项目前端统一通过同源 /api 反代访问后端，
 * 不需要 CORS；一旦配置白名单则只允许列出的来源，且不携带凭据。
 */
@Component
@ConfigurationProperties(prefix = "feitwnd.cors")
@Data
public class CorsProperties {

    /** 允许跨域访问的来源白名单（完整协议+域名，如 https://blog.example.com） */
    private List<String> allowedOrigins = new ArrayList<>();
}
