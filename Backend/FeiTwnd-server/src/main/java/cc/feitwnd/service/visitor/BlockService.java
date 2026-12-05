package cc.feitwnd.service.visitor;

/**
 * 访客封禁与频率限制服务
 */
public interface BlockService {

    /**
     * 检查访客是否处于封禁状态
     * @param visitorKey 访客身份key（第一方Cookie），为空时按指纹兜底判断
     * @param fingerprint 访客指纹
     */
    void checkIfBlocked(String visitorKey, String fingerprint);

    /**
     * 检查请求频率，超限自动封禁
     * @param visitorKey 访客身份key（第一方Cookie），为空时按指纹兜底
     * @param fingerprint 访客指纹
     * @param ip 客户端IP
     */
    void checkRateLimit(String visitorKey, String fingerprint, String ip);
}
