package cc.feitwnd.service.auth;

/**
 * 验证码服务（按账号维度隔离，避免跨账号使用与全局锁定）
 */
public interface VerifyCodeService {

    /**
     * 生成验证码
     */
    String generateCode();

    /**
     * 保存验证码并设置发送频率
     * @param account 账号（用户名）
     * @param code 验证码
     */
    void saveCode(String account, String code);

    /**
     * 该账号是否可以发送验证码（频率限制与锁定检查）
     * @param account 账号
     * @return 可以发送返回 true
     */
    boolean canSendCode(String account);

    /**
     * 获取该账号剩余验证码冷却时间(秒)
     * @param account 账号
     * @return 剩余秒数
     */
    Long getRemainingCooldown(String account);

    /**
     * 该账号是否被锁定
     * @param account 账号
     * @return 锁定返回 true
     */
    boolean isLocked(String account);

    /**
     * 获取该账号锁定剩余时间（分钟）
     * @param account 账号
     * @return 剩余分钟数
     */
    Long getLockRemainingMinutes(String account);

    /**
     * 该账号是否允许尝试验证
     * @param account 账号
     * @return 允许返回 true
     */
    boolean canAttempt(String account);

    /**
     * 验证该账号的验证码
     * @param account 账号
     * @param code 用户提交的验证码
     * @return 验证通过返回 true
     */
    boolean verifyCode(String account, String code);

    /**
     * 获取该账号剩余尝试次数
     * @param account 账号
     * @return 剩余次数
     */
    Long getRemainingAttempts(String account);
}
