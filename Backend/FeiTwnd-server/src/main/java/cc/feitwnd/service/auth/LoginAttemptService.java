package cc.feitwnd.service.auth;

/**
 * 登录失败计数与锁定服务
 * <p>
 * 主锁按"账号+IP"维度：同一来源连续失败达到阈值即锁定，不影响站长从其他网络登录。
 * 账号全局维度只计数告警、不锁定：后台只有一个管理员，若按账号全局锁定，
 * 任何知道用户名的人都能把站长锁在外面；而登录还需要邮箱验证码，单靠猜中密码无法进入后台。
 */
public interface LoginAttemptService {

    /**
     * 判断该账号在该 IP 上是否处于锁定中
     * @param username 账号
     * @param ip 客户端IP
     * @return 锁定中返回 true
     */
    boolean isLocked(String username, String ip);

    /**
     * 获取锁定剩余分钟数
     * @param username 账号
     * @param ip 客户端IP
     * @return 剩余分钟数，未锁定返回 0
     */
    long getLockRemainingMinutes(String username, String ip);

    /**
     * 记录一次登录失败，达到阈值时锁定
     * @param username 账号
     * @param ip 客户端IP
     */
    void recordFailure(String username, String ip);

    /**
     * 登录成功后清除该来源的失败计数
     * @param username 账号
     * @param ip 客户端IP
     */
    void clearFailures(String username, String ip);
}
