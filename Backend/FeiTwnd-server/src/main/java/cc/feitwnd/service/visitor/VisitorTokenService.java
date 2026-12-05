package cc.feitwnd.service.visitor;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 访客身份服务：从服务端签发的第一方身份 Cookie 解析访客身份
 *
 * 访客身份不使用前端可读的令牌：JS 能读到的东西在 XSS 场景下等同于公开，
 * 因此身份统一由 HttpOnly Cookie 承载，前端不参与也不感知。
 */
public interface VisitorTokenService {

    /**
     * 从请求中解析访客身份，返回可信visitorId
     * @param request 请求对象
     * @return 访客ID
     */
    Long resolveVisitorId(HttpServletRequest request);

    /**
     * 宽松解析访客身份：解析失败不抛异常返回 null，供公开查询接口按"匿名访客"处理
     * @param request 请求对象
     * @return 访客ID，解析失败返回 null
     */
    Long resolveVisitorIdOrNull(HttpServletRequest request);
}
