package cc.feitwnd.exception;

/**
 * 接口限流异常，对外返回 HTTP 429
 * <p>
 * 与 BlockedException（403，访客被封禁）区分：限流只是请求过快，稍后即可恢复，
 * 前端不应跳转到封禁页；不继承 BaseException，避免被当作 HTTP 200 的业务错误
 */
public class RateLimitException extends RuntimeException {
    public RateLimitException(String msg) {
        super(msg);
    }
}
