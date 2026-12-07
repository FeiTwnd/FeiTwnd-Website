package cc.feitwnd.exception;

/**
 * 登录失败异常：密码、验证码错误或来源被锁定，统一对外提示
 */
public class LoginFailedException extends BaseException {
    public LoginFailedException() {
    }
    public LoginFailedException(String msg) {
        super(msg);
    }
}
