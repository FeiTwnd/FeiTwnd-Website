package cc.feitwnd.utils;

/**
 * 日志脱敏工具：只用于写日志，不参与业务判断
 */
public final class MaskUtil {

    private MaskUtil() {
    }

    /**
     * 邮箱脱敏：保留本地部分首字符与完整域名，例如 a***@qq.com
     * <p>
     * 保留域名便于排查投递失败是否集中在某个邮箱服务商
     * @param email 原始邮箱，可能为空
     * @return 脱敏后的邮箱；为空或格式不合法时返回 "***"
     */
    public static String email(String email) {
        if (email == null) {
            return "***";
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
