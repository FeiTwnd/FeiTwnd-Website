package cc.feitwnd.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "feitwnd.visitor")
@Data
public class VisitorProperties {
    private String verifyCode;

    /** 访客身份Cookie名（服务端签发的匿名身份标识，前端不感知） */
    private String cookieName = "feitwnd_visitor";

    /** 访客身份Cookie作用域：多子站共享需设为 .yourdomain.com，留空则仅当前域名生效 */
    private String cookieDomain = "";

    /** 访客身份Cookie有效期（天）：主流浏览器会把Cookie有效期上限压到400天 */
    private int cookieMaxAgeDays = 400;
}
