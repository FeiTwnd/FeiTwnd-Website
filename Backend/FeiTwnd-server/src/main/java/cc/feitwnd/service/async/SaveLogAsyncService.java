package cc.feitwnd.service.async;

import cc.feitwnd.annotation.OperationLog;
import org.aspectj.lang.JoinPoint;

public interface SaveLogAsyncService {

    /**
     * 异步保存日志
     * @param joinPoint
     * @param result
     * @param error
     * @param operationLog
     */
    void saveLogAsync(JoinPoint joinPoint, Object result, Throwable error,
                      OperationLog operationLog);

    /**
     * 异步记录管理员登录审计日志
     * @param adminId 登录成功时的管理员ID，失败时为 null
     * @param username 登录账号
     * @param ip 客户端IP
     * @param success 是否登录成功
     * @param reason 失败原因，成功时为 null
     */
    void saveLoginLogAsync(Long adminId, String username, String ip, boolean success, String reason);
}
