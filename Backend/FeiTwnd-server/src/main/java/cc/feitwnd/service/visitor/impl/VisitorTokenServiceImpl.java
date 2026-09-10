package cc.feitwnd.service.visitor.impl;

import cc.feitwnd.constant.JwtClaimsConstant;
import cc.feitwnd.constant.MessageConstant;
import cc.feitwnd.entity.Visitors;
import cc.feitwnd.exception.UnauthorizedException;
import cc.feitwnd.mapper.VisitorMapper;
import cc.feitwnd.properties.JwtProperties;
import cc.feitwnd.properties.VisitorProperties;
import cc.feitwnd.service.visitor.VisitorTokenService;
import cc.feitwnd.utils.JwtUtil;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.Map;

@Service
public class VisitorTokenServiceImpl implements VisitorTokenService {

    // 访客令牌默认有效期：30天
    private static final long VISITOR_TOKEN_TTL = 30L * 24 * 60 * 60 * 1000;

    @Autowired
    private JwtProperties jwtProperties;
    @Autowired
    private VisitorProperties visitorProperties;
    @Autowired
    private VisitorMapper visitorMapper;

    @Override
    public String generateToken(Long visitorId, String fingerprint) {
        Map<String, Object> claims = new HashMap<>();
        claims.put(JwtClaimsConstant.VISITOR_ID, visitorId);
        claims.put(JwtClaimsConstant.VISITOR_FINGERPRINT, fingerprint);
        return JwtUtil.createJWT(jwtProperties.getSecretKey(), VISITOR_TOKEN_TTL, claims);
    }

    @Override
    public Long resolveVisitorIdOrNull(HttpServletRequest request) {
        // 1. 优先使用服务端签发的第一方身份Cookie（HttpOnly，前端与脚本都无法读取）
        Long cookieVisitorId = resolveFromCookie(request);
        if (cookieVisitorId != null) {
            return cookieVisitorId;
        }

        // 2. 兼容旧的访客令牌请求头（X-Visitor-Token + X-Visitor-Fingerprint）
        String token = request.getHeader(VISITOR_TOKEN_HEADER);
        String fingerprint = request.getHeader(VISITOR_FP_HEADER);
        if (!StringUtils.hasText(token) || !StringUtils.hasText(fingerprint)) {
            return null;
        }

        try {
            Claims claims = JwtUtil.parseJWT(jwtProperties.getSecretKey(), token);
            Object idObj = claims.get(JwtClaimsConstant.VISITOR_ID);
            Object fpObj = claims.get(JwtClaimsConstant.VISITOR_FINGERPRINT);
            if (idObj == null || fpObj == null) {
                return null;
            }
            if (!fingerprint.equals(String.valueOf(fpObj))) {
                return null;
            }
            return Long.valueOf(String.valueOf(idObj));
        } catch (Exception ex) {
            return null;
        }
    }

    @Override
    public Long resolveVisitorId(HttpServletRequest request) {
        Long visitorId = resolveVisitorIdOrNull(request);
        if (visitorId == null) {
            throw new UnauthorizedException(MessageConstant.VISITOR_TOKEN_INVALID);
        }
        return visitorId;
    }

    /**
     * 从第一方身份Cookie解析访客ID
     * @param request 请求对象
     * @return 访客ID，无有效身份时返回 null
     */
    private Long resolveFromCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        String cookieName = visitorProperties.getCookieName();
        for (Cookie cookie : cookies) {
            if (!cookieName.equals(cookie.getName()) || !StringUtils.hasText(cookie.getValue())) {
                continue;
            }
            Visitors visitor = visitorMapper.findByVisitorKey(cookie.getValue());
            if (visitor != null) {
                return visitor.getId();
            }
        }
        return null;
    }
}
