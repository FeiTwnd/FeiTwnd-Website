package cc.feitwnd.config;

import cc.feitwnd.interceptor.JwtTokenAdminInterceptor;
import cc.feitwnd.json.JacksonObjectMapper;
import cc.feitwnd.properties.CorsProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurationSupport;

import java.util.List;

/**
 * 配置类，注册web层相关组件
 */
@Configuration
@Slf4j
public class WebMvcConfiguration extends WebMvcConfigurationSupport {

    @Autowired
    private JwtTokenAdminInterceptor jwtTokenAdminInterceptor;
    @Autowired
    private CorsProperties corsProperties;

    /** 单页查询上限，防止公开接口被一次性拉取超大结果集 */
    private static final int MAX_PAGE_SIZE = 100;

    /**
     * 注册自定义拦截器
     * @param registry
     */
    protected void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(jwtTokenAdminInterceptor)
                .addPathPatterns("/admin/**")
                .excludePathPatterns("/admin/admin/login")
                .excludePathPatterns("/admin/admin/sendCode")
                .excludePathPatterns("/admin/admin/logout");

        // API 响应禁止 CDN/浏览器缓存，防止 GET 请求返回过期数据
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                response.setHeader("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0");
                response.setHeader("Pragma", "no-cache");
                return true;
            }
        }).addPathPatterns("/admin/**", "/blog/**","/cv/**","/home/**");

        // 分页参数保护：限制 pageSize 上限，避免公开接口被一次拉取百万级数据导致资源耗尽
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                String pageSize = request.getParameter("pageSize");
                if (pageSize != null && !pageSize.isBlank()) {
                    int size;
                    try {
                        size = Integer.parseInt(pageSize.trim());
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("pageSize 必须是数字");
                    }
                    if (size < 1 || size > MAX_PAGE_SIZE) {
                        throw new IllegalArgumentException("pageSize 必须在 1-" + MAX_PAGE_SIZE + " 之间");
                    }
                }
                return true;
            }
        }).addPathPatterns("/**");
    }

    /**
     * 配置跨域支持：默认关闭，仅在显式配置白名单时开启，且不允许携带凭据
     * @param registry 跨域注册器
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        List<String> allowedOrigins = corsProperties.getAllowedOrigins();
        if (allowedOrigins == null || allowedOrigins.isEmpty()) {
            log.info("未配置 feitwnd.cors.allowed-origins，跨域访问已关闭（同源反代部署无需跨域）");
            return;
        }
        registry.addMapping("/**")
                .allowedOrigins(allowedOrigins.toArray(new String[0]))
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                // 身份凭证走同源 Cookie / Authorization 头，跨域不需要携带凭据
                .allowCredentials(false)
                .maxAge(3600);
    }

    /**
     * 扩展消息转换器, 将Java对象转换为JSON格式的响应数据
     * @param converters
     */
    @Override
    protected void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        // 创建消息转换器对象
        MappingJackson2HttpMessageConverter converter = new MappingJackson2HttpMessageConverter();
        // 设置对象转换器，底层使用FastJSON将Java对象转为JSON
        converter.setObjectMapper(new JacksonObjectMapper());
        // 将消息转换器加入到容器中
        converters.add(0, converter);
    }
}
