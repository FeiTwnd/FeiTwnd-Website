package cc.feitwnd.controller.blog;

import cc.feitwnd.annotation.RateLimit;
import cc.feitwnd.dto.ArticleCommentDTO;
import cc.feitwnd.dto.ArticleCommentEditDTO;
import cc.feitwnd.result.Result;
import cc.feitwnd.service.article.ArticleCommentService;
import cc.feitwnd.service.visitor.VisitorTokenService;
import cc.feitwnd.vo.ArticleCommentVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 博客端文章评论接口
 */
@RestController("blogArticleCommentController")
@RequestMapping("/blog/articleComment")
@Slf4j
public class ArticleCommentController {

    @Autowired
    private ArticleCommentService articleCommentService;
    @Autowired
    private VisitorTokenService visitorTokenService;

    /**
     * 根据文章ID获取评论列表（树形结构，含当前访客自己的未审核评论）
     * 访客身份由服务端从第一方 Cookie 解析，不接受前端传入的 visitorId，避免越权读取他人未审核内容
     */
    @GetMapping("/article/{articleId}")
    public Result<List<ArticleCommentVO>> getCommentTree(@PathVariable Long articleId,
                                                         HttpServletRequest request) {
        Long visitorId = visitorTokenService.resolveVisitorIdOrNull(request);
        log.info("博客端获取文章评论树: articleId={}, visitorId={}", articleId, visitorId);
        List<ArticleCommentVO> commentTree = articleCommentService.getCommentTree(articleId, visitorId);
        return Result.success(commentTree);
    }

    /**
     * 提交评论（添加评论/回复评论）
     */
    @PostMapping
    @RateLimit(type = RateLimit.Type.IP, tokens = 5, burstCapacity = 8,
              timeWindow = 60, message = "评论过于频繁，请稍后再试")
    public Result<String> submitComment(@Valid @RequestBody ArticleCommentDTO articleCommentDTO,
                                        HttpServletRequest request) {
        // 验证访客身份，覆盖DTO中的visitorId，防止伪造
        Long visitorId = visitorTokenService.resolveVisitorId(request);
        articleCommentDTO.setVisitorId(visitorId);
        // 禁止打印 DTO：其中含邮箱/QQ号
        log.info("访客提交文章评论: articleId={}, parentId={}, visitorId={}",
                articleCommentDTO.getArticleId(), articleCommentDTO.getParentId(), visitorId);
        articleCommentService.submitComment(articleCommentDTO, request);
        return Result.success();
    }

    /**
     * 访客编辑评论
     */
    @PutMapping("/edit")
    @RateLimit(type = RateLimit.Type.IP, tokens = 5, burstCapacity = 8,
              timeWindow = 60, message = "操作过于频繁，请稍后再试")
    public Result<String> editComment(@Valid @RequestBody ArticleCommentEditDTO editDTO,
                                      HttpServletRequest request) {
        Long visitorId = visitorTokenService.resolveVisitorId(request);
        editDTO.setVisitorId(visitorId);
        log.info("访客编辑评论: id={}, visitorId={}", editDTO.getId(), visitorId);
        articleCommentService.editComment(editDTO);
        return Result.success();
    }

    /**
     * 访客删除评论
     */
    @DeleteMapping("/{id}")
    @RateLimit(type = RateLimit.Type.IP, tokens = 5, burstCapacity = 8,
              timeWindow = 60, message = "操作过于频繁，请稍后再试")
    public Result<String> deleteComment(@PathVariable Long id, HttpServletRequest request) {
        Long visitorId = visitorTokenService.resolveVisitorId(request);
        log.info("访客删除评论: id={}, visitorId={}", id, visitorId);
        articleCommentService.visitorDeleteComment(id, visitorId);
        return Result.success();
    }
}
