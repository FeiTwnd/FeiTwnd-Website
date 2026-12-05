package cc.feitwnd.handler;

import cc.feitwnd.constant.MessageConstant;
import cc.feitwnd.result.Result;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 容器级错误兜底：/error 只返回 JSON
 * <p>
 * 异常逃出 DispatcherServlet 后，容器会按 ErrorPage[location=/error] 转发到 /error。默认的
 * BasicErrorController 在客户端 Accept: text/html 时返回 ModelAndView("error")，而本项目没有模板引擎，
 * 视图名 error 会被默认的 InternalResourceViewResolver 当作转发 URL，形成自我转发并抛出
 * ServletException: Circular view path [error]。这里接管 /error 直接写 JSON，不再解析视图，
 * 该循环从根上不可能再出现（本类同时显式指定 Content-Type，避免同样的 Accept 协商问题）
 */
@RestController
@Slf4j
public class JsonErrorController implements ErrorController {

    /**
     * 容器错误兜底入口
     * @param request 当前请求，错误状态码与原始请求地址从容器写入的属性中读取
     * @return 统一 JSON 结构的错误响应
     */
    @RequestMapping("/error")
    public ResponseEntity<Result<Void>> handle(HttpServletRequest request) {
        Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int code = status instanceof Integer value ? value : HttpStatus.INTERNAL_SERVER_ERROR.value();
        log.warn("容器错误兜底：status={}, uri={}", code,
                request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI));
        return ResponseEntity.status(code)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Result.error(MessageConstant.UNKNOWN_ERROR));
    }

}
