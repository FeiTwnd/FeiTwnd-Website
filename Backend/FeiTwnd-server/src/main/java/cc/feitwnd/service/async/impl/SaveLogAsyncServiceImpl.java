package cc.feitwnd.service.async.impl;

import cc.feitwnd.annotation.OperationLog;
import cc.feitwnd.constant.StatusConstant;
import cc.feitwnd.context.BaseContext;
import cc.feitwnd.entity.OperationLogs;
import cc.feitwnd.enumeration.OperationType;
import cc.feitwnd.service.async.SaveLogAsyncService;
import cc.feitwnd.service.system.OperationLogService;
import com.alibaba.fastjson.JSON;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@Service
@Slf4j
public class SaveLogAsyncServiceImpl implements SaveLogAsyncService {

    @Autowired
    private OperationLogService operationLogService;

    /**
     * SpEL表达式解析器
     */
    private final ExpressionParser parser = new SpelExpressionParser();

    /**
     * 参数名发现器
     */
    private final ParameterNameDiscoverer discoverer = new DefaultParameterNameDiscoverer();

    /**
     * 异步保存日志
     * @param joinPoint
     * @param result
     * @param error
     * @param operationLog
     */
    @Async("taskExecutor")
    public void saveLogAsync(JoinPoint joinPoint, Object result,
                             Throwable error, OperationLog operationLog) {
        OperationLogs operationLogs = new OperationLogs();

        try {
            // 保存基本信息
            operationLogs.setOperationType(operationLog.value().toString());
            operationLogs.setOperationTarget(operationLog.target());
            operationLogs.setOperationTime(LocalDateTime.now());

            // 记录操作结果
            if (error != null) {
                operationLogs.setResult(StatusConstant.DISABLE); // 失败
                operationLogs.setErrorMessage(getErrorMessage(error));
            } else {
                operationLogs.setResult(StatusConstant.ENABLE); // 成功
            }

            // 记录操作用户
            Long adminId = BaseContext.getCurrentId();
            if (adminId != null) {
                operationLogs.setAdminId(adminId);
            }

            // 获取目标ID,从SpEL表达式中解析
            if (!operationLog.targetId().isEmpty()) {
                Integer targetId = parseTargetId(joinPoint, operationLog.targetId());
                if (targetId != null) {
                    operationLogs.setTargetId(targetId);
                }
            }

            // 记录操作数据
            if (operationLog.saveData()) {
                String operateData = buildOperateData(joinPoint);
                operationLogs.setOperateData(operateData);
            }

            // 保存到数据库
            operationLogService.save(operationLogs);
        } catch (Exception e) {
            log.error("保存操作日志失败", e);
        }
    }

    /**
     * 异步记录管理员登录审计日志
     * <p>
     * 只记录账号、IP 与结果，不记录口令和验证码；账号截断到 50 字符，防止超长输入撑大日志
     */
    @Async("taskExecutor")
    public void saveLoginLogAsync(Long adminId, String username, String ip, boolean success, String reason) {
        try {
            Map<String, Object> data = new HashMap<>();
            String safeUsername = username == null ? "" : username;
            data.put("username", safeUsername.length() > 50 ? safeUsername.substring(0, 50) : safeUsername);
            data.put("ip", ip);

            OperationLogs operationLogs = new OperationLogs();
            operationLogs.setAdminId(adminId);
            operationLogs.setOperationType(OperationType.LOGIN.toString());
            operationLogs.setOperationTarget("管理员登录");
            operationLogs.setOperateData(JSON.toJSONString(data));
            operationLogs.setResult(success ? StatusConstant.ENABLE : StatusConstant.DISABLE);
            operationLogs.setErrorMessage(reason);
            operationLogs.setOperationTime(LocalDateTime.now());
            operationLogService.save(operationLogs);
        } catch (Exception e) {
            log.error("保存登录审计日志失败", e);
        }
    }

    /**
     * 获取错误信息
     */
    private String getErrorMessage(Throwable error) {
        if (error == null) {
            return null;
        }

        // 构建错误信息
        StringBuilder sb = new StringBuilder();
        sb.append(error.getClass().getSimpleName())
                .append(": ")
                .append(error.getMessage());

        // 限制错误信息长度
        String message = sb.toString();
        if (message.length() > 1000) {
            message = message.substring(0, 1000) + "...";
        }

        return message;
    }

    /**
     * 解析目标ID（SpEL表达式）
     */
    private Integer parseTargetId(JoinPoint joinPoint, String targetIdExpression) {
        try {
            if (targetIdExpression == null || targetIdExpression.isEmpty()) {
                return null;
            }

            // 创建SpEL上下文
            StandardEvaluationContext context = new StandardEvaluationContext();

            // 设置参数
            Object[] args = joinPoint.getArgs();
            String[] paramNames = discoverer.getParameterNames(
                    ((MethodSignature) joinPoint.getSignature()).getMethod()
            );

            if (paramNames != null) {
                for (int i = 0; i < paramNames.length; i++) {
                    context.setVariable(paramNames[i], args[i]);
                }
            }

            // 设置方法参数（p0, p1, p2...）
            for (int i = 0; i < args.length; i++) {
                context.setVariable("p" + i, args[i]);
            }

            // 解析表达式
            Expression expression = parser.parseExpression(targetIdExpression);
            Object value = expression.getValue(context);

            // 如果是集合类型（批量操作 #ids），取第一个元素
            if (value instanceof java.util.Collection<?> col) {
                if (col.isEmpty()) return null;
                value = col.iterator().next();
            }

            if (value instanceof Number) {
                return ((Number) value).intValue();
            } else if (value != null) {
                try {
                    return Integer.parseInt(value.toString());
                } catch (NumberFormatException e) {
                    log.warn("目标ID无法转换为整数: {}", value);
                    return null;
                }
            }

            return null;

        } catch (Exception e) {
            log.warn("解析目标ID表达式失败: {}", targetIdExpression, e);
            return null;
        }
    }

    /**
     * 构建操作数据
     */
    private String buildOperateData(JoinPoint joinPoint) {
        try {
            Object[] args = joinPoint.getArgs();
            if (args == null || args.length == 0) {
                return null;
            }

            // 构建参数Map
            Map<String, Object> params = new HashMap<>();
            MethodSignature signature = (MethodSignature) joinPoint.getSignature();
            String[] paramNames = discoverer.getParameterNames(signature.getMethod());

            for (int i = 0; i < args.length; i++) {
                String paramName = (paramNames != null && i < paramNames.length)
                        ? paramNames[i] : "arg" + i;

                // 跳过不可序列化的 Servlet / IO 类型参数
                if (args[i] instanceof ServletRequest
                        || args[i] instanceof ServletResponse
                        || args[i] instanceof MultipartFile) {
                    continue;
                }

                // 敏感参数过滤
                Object paramValue = filterSensitiveParam(paramName, args[i]);
                params.put(paramName, paramValue);
            }

            // 转换为JSON（过滤敏感字段）
            String json = JSON.toJSONString(params);
            if (json != null && json.length() > 5000) {
                // operate_data 字段是 JSON 类型，不能直接截断字符串，否则会变成非法 JSON
                Map<String, Object> compact = new HashMap<>();
                compact.put("truncated", true);
                compact.put("originalLength", json.length());
                compact.put("preview", json.substring(0, 3000));
                return JSON.toJSONString(compact);
            }
            return json;

        } catch (Exception e) {
            log.warn("构建操作数据失败", e);
            return null;
        }
    }

    /**
     * 过滤敏感参数
     */
    private Object filterSensitiveParam(String paramName, Object paramValue) {
        if (paramValue == null) {
            return null;
        }

        // 检查参数名是否包含敏感词
        String lowerParamName = paramName.toLowerCase();
        if (lowerParamName.contains("password") ||
                lowerParamName.contains("pwd") ||
                lowerParamName.contains("token") ||
                lowerParamName.contains("salt") ||
                lowerParamName.contains("secret")) {
            return "***";
        }

        return paramValue;
    }
}
