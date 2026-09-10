package cc.feitwnd.constant;

/**
 * 访客缓存键常量
 *
 * 访客身份以服务端签发的身份key（第一方Cookie）为准，指纹仅作为无Cookie时的兜底，
 * 这里集中管理相关 Redis 前缀，避免多处硬编码导致读写不一致。
 */
public class VisitorCacheConstant {

    /** 访客身份缓存前缀：visitor:key:{visitorKey} */
    public static final String VISITOR_KEY = "visitor:key:";

    /** 指纹到身份key的兜底映射前缀：visitor:fpmap:{fingerprint} */
    public static final String FINGERPRINT_KEY_MAP = "visitor:fpmap:";

    /** 按身份key的封禁缓存前缀：visitor:blocked:{visitorKey} */
    public static final String BLOCKED_KEY = "visitor:blocked:";

    /** 按指纹的封禁缓存前缀（无身份Cookie时兜底）：visitor:blocked:fp:{fingerprint} */
    public static final String BLOCKED_FP_KEY = "visitor:blocked:fp:";

    /** 频率限制缓存前缀：visitor:rate:ip:{ip} / visitor:rate:id:{identity} */
    public static final String RATE_LIMIT_KEY = "visitor:rate:";
}
