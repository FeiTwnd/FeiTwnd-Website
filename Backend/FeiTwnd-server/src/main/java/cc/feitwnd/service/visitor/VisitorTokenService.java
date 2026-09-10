package cc.feitwnd.service.visitor;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 访客令牌服务：签发与校验访客身份令牌
 */
public interface VisitorTokenService {

    String VISITOR_TOKEN_HEADER = "X-Visitor-Token";
    String VISITOR_FP_HEADER = "X-Visitor-Fingerprint";

    /**
     * 为访客签发令牌（绑定访客ID+指纹）
     */
    String generateToken(Long visitorId, String fingerprint);

    /**
     * 从请求中解析并校验访客令牌，返回可信visitorId
     */
    Long resolveVisitorId(HttpServletRequest request);

    /**
     * 宽松解析访客身份：优先第一方身份Cookie，其次兼容旧的访客令牌请求头。
     * 解析失败不抛异常，返回 null，供公开查询接口按"匿名访客"处理。
     *
     * @param request 请求对象
     * @return 访客ID，解析失败返回 null
     */
    Long resolveVisitorIdOrNull(HttpServletRequest request);
}
