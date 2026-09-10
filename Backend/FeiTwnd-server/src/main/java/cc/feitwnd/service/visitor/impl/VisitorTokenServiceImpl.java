package cc.feitwnd.service.visitor.impl;

import cc.feitwnd.constant.MessageConstant;
import cc.feitwnd.entity.Visitors;
import cc.feitwnd.exception.UnauthorizedException;
import cc.feitwnd.mapper.VisitorMapper;
import cc.feitwnd.properties.VisitorProperties;
import cc.feitwnd.service.visitor.VisitorTokenService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 访客身份服务实现：只认服务端签发的第一方身份 Cookie
 */
@Service
public class VisitorTokenServiceImpl implements VisitorTokenService {

    @Autowired
    private VisitorProperties visitorProperties;
    @Autowired
    private VisitorMapper visitorMapper;

    @Override
    public Long resolveVisitorIdOrNull(HttpServletRequest request) {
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

    @Override
    public Long resolveVisitorId(HttpServletRequest request) {
        Long visitorId = resolveVisitorIdOrNull(request);
        if (visitorId == null) {
            throw new UnauthorizedException(MessageConstant.VISITOR_TOKEN_INVALID);
        }
        return visitorId;
    }
}
