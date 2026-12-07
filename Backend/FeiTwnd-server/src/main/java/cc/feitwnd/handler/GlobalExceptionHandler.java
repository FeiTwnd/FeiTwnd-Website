package cc.feitwnd.handler;

import cc.feitwnd.constant.MessageConstant;
import cc.feitwnd.exception.BaseException;
import cc.feitwnd.exception.BlockedException;
import cc.feitwnd.exception.GuestReadOnlyException;
import cc.feitwnd.exception.RateLimitException;
import cc.feitwnd.exception.TokenException;
import cc.feitwnd.result.Result;
import lombok.extern.slf4j.Slf4j;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.NoHandlerFoundException;

import java.sql.SQLIntegrityConstraintViolationException;
import java.util.stream.Collectors;

/**
 * 全局异常处理器，处理项目中抛出的业务异常
 * <p>
 * 所有处理方法统一经 {@link #errorResponse(HttpStatus, String)} 返回 ResponseEntity 并显式指定
 * Content-Type: application/json。原因：处理器返回值同样要走内容协商，Spring 只有在响应头
 * Content-Type 已是具体类型时才跳过与请求头 Accept 的协商；直接返回 Result 对象时，客户端若只声明
 * Accept: text/html（扫描器与部分探针会这样发），处理器自身会以 HttpMediaTypeNotAcceptableException
 * 失败，异常写不出去还会被兜底分支记成 ERROR，最终转发到 /error 触发 Circular view path。
 */
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    /**
     * 捕获业务异常
     * <p>
     * 历史契约是 HTTP 200 + code=0，这里显式保持 200，避免改动前端拦截器依赖的判定
     * @param ex 业务异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(BaseException ex){
        log.warn("业务异常：{}", ex.getMessage());
        return errorResponse(HttpStatus.OK, ex.getMessage());
    }

    /**
     * 令牌异常
     * @param ex 令牌异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(TokenException ex){
        log.warn("令牌异常：{}", ex.getMessage());
        return errorResponse(HttpStatus.UNAUTHORIZED, ex.getMessage());
    }

    /**
     * 访客封禁异常
     * @param ex 封禁异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(BlockedException ex){
        log.warn("封禁异常：{}", ex.getMessage());
        return errorResponse(HttpStatus.FORBIDDEN, ex.getMessage());
    }

    /**
     * 接口限流异常
     * @param ex 限流异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(RateLimitException ex){
        log.warn("限流异常：{}", ex.getMessage());
        return errorResponse(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage());
    }

    /**
     * 游客只读异常
     * @param ex 游客只读异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(GuestReadOnlyException ex){
        log.warn("游客只读异常：{}", ex.getMessage());
        return errorResponse(HttpStatus.FORBIDDEN, ex.getMessage());
    }

    /**
     * 捕获参数校验异常（@Valid校验失败）
     * @param ex 参数校验异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(MethodArgumentNotValidException ex){
        String errorMsg = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .collect(Collectors.joining("; "));
        log.warn("参数校验异常：{}", errorMsg);
        return errorResponse(HttpStatus.BAD_REQUEST, errorMsg);
    }

    /**
     * 请求体JSON格式错误（例如数组传对象、字段格式非法）
     * @param ex 请求体解析异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(HttpMessageNotReadableException ex){
        log.warn("请求体解析异常：{}", ex.getMostSpecificCause().getMessage());
        return errorResponse(HttpStatus.BAD_REQUEST, "请求体格式错误");
    }

    /**
     * 路径参数/查询参数类型不匹配
     * @param ex 参数类型不匹配异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(MethodArgumentTypeMismatchException ex){
        log.warn("参数类型不匹配：{}={}, 目标类型={}",
                ex.getName(), ex.getValue(), ex.getRequiredType() == null ? "unknown" : ex.getRequiredType().getSimpleName());
        return errorResponse(HttpStatus.BAD_REQUEST, "参数类型错误：" + ex.getName());
    }

    /**
     * 数据库唯一约束/外键约束异常（SQL 层直接抛出）
     * @param ex 数据库约束异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(SQLIntegrityConstraintViolationException ex){
        log.warn("数据库约束异常：{}", ex.getMessage());
        return errorResponse(HttpStatus.BAD_REQUEST, resolveConstraintMessage(ex));
    }

    /**
     * 数据库唯一约束/外键约束异常（Spring 翻译后抛出）
     * @param ex 数据库约束异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(DataIntegrityViolationException ex){
        log.warn("数据库约束异常：{}", ex.getMostSpecificCause() != null
                ? ex.getMostSpecificCause().getMessage() : ex.getMessage());
        return errorResponse(HttpStatus.BAD_REQUEST, resolveConstraintMessage(ex));
    }

    /**
     * 请求方法不支持异常
     * @param ex 请求方法不支持异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(HttpRequestMethodNotSupportedException ex){
        log.warn("请求方法不支持：{}", ex.getMessage());
        return errorResponse(HttpStatus.METHOD_NOT_ALLOWED, "不支持的请求方法：" + ex.getMethod());
    }

    /**
     * 缺少请求参数异常
     * @param ex 缺少请求参数异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(MissingServletRequestParameterException ex){
        log.warn("缺少请求参数：{}", ex.getMessage());
        return errorResponse(HttpStatus.BAD_REQUEST, "缺少必要参数：" + ex.getParameterName());
    }

    /**
     * 请求路径不存在异常
     * @param ex 请求路径不存在异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(NoHandlerFoundException ex){
        log.warn("请求路径不存在：{} {}", ex.getHttpMethod(), ex.getRequestURL());
        return errorResponse(HttpStatus.NOT_FOUND, "请求地址不存在");
    }

    /**
     * 文件上传大小超限异常
     * @param ex 上传超限异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(MaxUploadSizeExceededException ex){
        log.warn("文件上传大小超限：{}", ex.getMessage());
        return errorResponse(HttpStatus.PAYLOAD_TOO_LARGE, "上传文件过大（单个文件不超过60MB，单次请求不超过100MB）");
    }

    /**
     * 其余 multipart 解析失败（非 multipart 请求访问上传接口、请求体截断等）
     * @param ex multipart 异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(MultipartException ex){
        log.warn("multipart 请求解析失败：{}", ex.getMessage());
        return errorResponse(HttpStatus.BAD_REQUEST, "文件上传请求格式错误");
    }

    /**
     * 缺少 multipart 文件部分
     * @param ex 缺少请求部分异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(MissingServletRequestPartException ex){
        log.warn("缺少上传文件：{}", ex.getRequestPartName());
        return errorResponse(HttpStatus.BAD_REQUEST, "缺少必要参数：" + ex.getRequestPartName());
    }

    /**
     * 请求 Content-Type 不受支持（例如 JSON 接口收到 text/plain）
     * @param ex 媒体类型不支持异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(HttpMediaTypeNotSupportedException ex){
        log.warn("请求类型不受支持：{}", ex.getContentType());
        return errorResponse(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "不支持的请求类型");
    }

    /**
     * 请求绑定异常：缺少请求头、Cookie、路径变量等
     * <p>
     * 缺少查询参数（MissingServletRequestParameterException）是它的子类，已由更具体的处理方法接管
     * @param ex 请求绑定异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(ServletRequestBindingException ex){
        log.warn("请求绑定异常：{}", ex.getMessage());
        return errorResponse(HttpStatus.BAD_REQUEST, "请求参数不完整");
    }

    /**
     * 方法参数校验失败（@RequestParam/@PathVariable 上的 @Min、@NotBlank 等）
     * @param ex 方法参数校验异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(HandlerMethodValidationException ex){
        String errorMsg = ex.getAllErrors().stream()
                .map(MessageSourceResolvable::getDefaultMessage)
                .collect(Collectors.joining("; "));
        log.warn("方法参数校验异常：{}", errorMsg);
        return errorResponse(HttpStatus.BAD_REQUEST, errorMsg.isEmpty() ? "参数校验失败" : errorMsg);
    }

    /**
     * Bean Validation 约束异常（@Validated 类上的方法级校验）
     * @param ex 约束违反异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(ConstraintViolationException ex){
        String errorMsg = ex.getConstraintViolations().stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.joining("; "));
        log.warn("约束校验异常：{}", errorMsg);
        return errorResponse(HttpStatus.BAD_REQUEST, errorMsg.isEmpty() ? "参数校验失败" : errorMsg);
    }

    /**
     * 静态资源不存在（扫描器探测随机路径时最常见）
     * @param ex 资源不存在异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(NoResourceFoundException ex){
        log.warn("资源不存在：{} {}", ex.getHttpMethod(), ex.getResourcePath());
        return errorResponse(HttpStatus.NOT_FOUND, "请求地址不存在");
    }

    /**
     * 客户端已断开连接，响应已无法写出
     * <p>
     * 返回 null 表示不再尝试写响应体；只记 DEBUG，避免断网/刷新页面被记成 ERROR
     * @param ex 响应不可用异常
     * @return null
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(AsyncRequestNotUsableException ex){
        log.debug("客户端已断开连接：{}", ex.getMessage());
        return null;
    }

    /**
     * 客户端 Accept 头不接受 JSON
     * <p>
     * 这是客户端声明问题，不是服务端故障，因此单独处理：只记 WARN，并返回 406 + JSON。
     * 不单独处理时它会落进下面的未知异常兜底分支被记成 ERROR，污染日志并触发误报告警
     * @param ex 内容协商失败异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(HttpMediaTypeNotAcceptableException ex){
        log.warn("客户端不接受应答类型：{}", ex.getMessage());
        return errorResponse(HttpStatus.NOT_ACCEPTABLE, "客户端不接受应答类型");
    }

    /**
     * 参数校验异常：如分页参数超出上限
     * @param ex 参数异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(IllegalArgumentException ex){
        log.warn("参数异常：{}", ex.getMessage());
        return errorResponse(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /**
     * 兜底异常处理
     * <p>
     * MyBatis 的约束异常在部分场景下顶层类型是未被 Spring 翻译的 PersistenceException，
     * 会直接命中本兜底分支。这里先遍历异常链尝试识别数据库约束冲突，
     * 识别不到才返回带异常类型的可诊断信息，便于排查。
     * @param ex 未知异常
     * @return 错误响应
     */
    @ExceptionHandler
    public ResponseEntity<Result<Void>> exceptionHandler(Exception ex){
        if (isClientAbort(ex)) {
            log.debug("客户端已断开连接：{}", ex.getMessage());
            return null;
        }
        String constraintMessage = matchConstraintMessage(ex);
        if (constraintMessage != null) {
            log.warn("数据库约束异常（兜底捕获）：{}", ex.getMessage());
            return errorResponse(HttpStatus.BAD_REQUEST, constraintMessage);
        }
        log.error("未知异常（{}）：", ex.getClass().getName(), ex);
        // 不把内部异常类名回显给客户端，细节只留在服务端日志
        return errorResponse(HttpStatus.INTERNAL_SERVER_ERROR, MessageConstant.UNKNOWN_ERROR);
    }

    /**
     * 统一构造错误响应
     * <p>
     * 显式指定 Content-Type：Spring 在响应头 Content-Type 已确定为具体类型时不再与请求的 Accept 头协商，
     * 这是错误响应不依赖客户端 Accept 的关键；状态码统一在此处指定，不再使用 @ResponseStatus
     * @param status HTTP 状态码
     * @param message 提示信息
     * @return 统一 JSON 结构的错误响应
     */
    private ResponseEntity<Result<Void>> errorResponse(HttpStatus status, String message) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Result.error(message));
    }

    /**
     * 判断异常链中是否为客户端主动断开（Tomcat ClientAbortException / Broken pipe）
     * <p>
     * 按类名匹配，避免直接依赖 Tomcat 内部类
     */
    private boolean isClientAbort(Throwable ex) {
        Throwable current = ex;
        int depth = 0;
        while (current != null && depth++ < 10) {
            if ("org.apache.catalina.connector.ClientAbortException".equals(current.getClass().getName())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    /**
     * 解析约束异常的友好信息（已知是约束异常，从异常链中提取）
     */
    private String resolveConstraintMessage(Throwable ex) {
        String message = matchConstraintMessage(ex);
        return message != null ? message : "数据校验失败，请检查提交的内容";
    }

    /**
     * 遍历异常链，识别数据库唯一/外键约束冲突并返回友好信息；无法识别返回 null。
     * 遍历整条 cause 链，兼容异常已被 Spring 翻译或仍为原始 MyBatis/JDBC 异常两种情况。
     */
    private String matchConstraintMessage(Throwable ex) {
        Throwable current = ex;
        int depth = 0;
        while (current != null && depth++ < 10) {
            String message = current.getMessage();
            if (message != null) {
                if (message.contains("Duplicate entry")) {
                    return resolveDuplicateKeyMessage(message);
                }
                if (message.contains("foreign key constraint fails")) {
                    return "操作失败：存在关联数据，请先处理关联项";
                }
                if (message.contains("cannot be null")) {
                    return "必填字段不能为空";
                }
            }
            current = current.getCause();
        }
        return null;
    }

    private String resolveDuplicateKeyMessage(String message) {
        String friendly = mapDuplicateKeyToMessage(message);
        if (friendly != null) {
            return friendly;
        }
        String[] split = message.split(" ");
        String value = split.length > 2 ? split[2] : "";
        return value + MessageConstant.ALREADY_EXIST;
    }

    private String mapDuplicateKeyToMessage(String message) {
        String key = extractDuplicateKey(message);
        if (key == null) {
            return null;
        }
        if (key.contains("article.slug") || key.contains("slug")) {
            return "Slug 已存在";
        }
        if (key.contains("system_config.config_key") || key.contains("config_key")) {
            return "配置键已存在";
        }
        if (key.contains("uk_tag_name")) {
            return "标签名称已存在";
        }
        if (key.contains("uk_tag_slug")) {
            return "标签 Slug 已存在";
        }
        if (key.contains("uk_article_tag")) {
            return "文章标签已存在";
        }
        if (key.contains("uk_article_visitor")) {
            return "已点赞";
        }
        if (key.contains("uk_visitor_fingerprint")) {
            return "访客已存在";
        }
        return null;
    }

    private String extractDuplicateKey(String message) {
        int keyIndex = message.indexOf("for key '");
        if (keyIndex < 0) {
            return null;
        }
        int start = keyIndex + "for key '".length();
        int end = message.indexOf("'", start);
        if (end <= start) {
            return null;
        }
        return message.substring(start, end);
    }

}
