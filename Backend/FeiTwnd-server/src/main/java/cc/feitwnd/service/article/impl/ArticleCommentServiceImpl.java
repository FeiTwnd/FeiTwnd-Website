package cc.feitwnd.service.article.impl;

import cc.feitwnd.constant.StatusConstant;
import cc.feitwnd.dto.ArticleCommentDTO;
import cc.feitwnd.dto.ArticleCommentEditDTO;
import cc.feitwnd.dto.ArticleCommentPageQueryDTO;
import cc.feitwnd.dto.ArticleCommentReplyDTO;
import cc.feitwnd.entity.ArticleComments;
import cc.feitwnd.entity.Articles;
import cc.feitwnd.exception.ValidationException;
import cc.feitwnd.mapper.ArticleCommentMapper;
import cc.feitwnd.mapper.ArticleMapper;
import cc.feitwnd.properties.EmailProperties;
import cc.feitwnd.properties.WebsiteProperties;
import cc.feitwnd.result.PageResult;
import cc.feitwnd.service.article.ArticleCommentService;
import cc.feitwnd.service.auth.CaptchaService;
import cc.feitwnd.service.email.AsyncEmailService;
import cc.feitwnd.service.visitor.UserAgentService;
import cc.feitwnd.utils.IpUtil;
import cc.feitwnd.utils.MarkdownUtil;
import cc.feitwnd.vo.ArticleCommentVO;
import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 文章评论服务实现
 */
@Slf4j
@Service
public class ArticleCommentServiceImpl implements ArticleCommentService {

    @Autowired
    private ArticleCommentMapper articleCommentMapper;

    @Autowired
    private ArticleMapper articleMapper;

    @Autowired
    private UserAgentService userAgentService;

    @Autowired
    private AsyncEmailService asyncEmailService;

    @Autowired
    private WebsiteProperties websiteProperties;

    @Autowired
    private EmailProperties emailProperties;

    @Autowired
    private CaptchaService captchaService;

    /**
     * 分页条件查询评论（时间、是否审核）
     * @param articleCommentPageQueryDTO
     * @return
     */
    public PageResult pageQuery(ArticleCommentPageQueryDTO articleCommentPageQueryDTO) {
        PageHelper.startPage(articleCommentPageQueryDTO.getPage(), articleCommentPageQueryDTO.getPageSize());
        Page<ArticleComments> page = (Page<ArticleComments>) articleCommentMapper.pageQuery(articleCommentPageQueryDTO);
        return new PageResult(page.getTotal(), page.getResult());
    }

    /**
     * 根据文章ID查询评论
     * @param articleId
     * @return
     */
    public List<ArticleComments> getByArticleId(Long articleId) {
        return articleCommentMapper.getByArticleId(articleId);
    }

    /**
     * 批量审核通过评论
     * @param ids
     */
    @Transactional
    public void batchApprove(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        // 批量查询，只对"当前未审核"的评论按文章聚合评论数增量，避免循环内逐条查询/更新
        Map<Long, Integer> incrementByArticle = new HashMap<>();
        for (ArticleComments comment : articleCommentMapper.getByIds(ids)) {
            if (comment.getArticleId() != null
                    && (comment.getIsApproved() == null || comment.getIsApproved() == 0)) {
                incrementByArticle.merge(comment.getArticleId(), 1, Integer::sum);
            }
        }
        incrementByArticle.forEach(articleCommentMapper::addCommentCount);
        articleCommentMapper.batchApprove(ids);
    }

    /**
     * 批量删除评论
     * @param ids
     */
    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "articleList", allEntries = true),
            @CacheEvict(value = "articleDetail", allEntries = true),
            @CacheEvict(value = "blogReport", allEntries = true)
    })
    public void batchDelete(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        // 批量查询后按文章聚合评论数减量，避免循环内逐条查询与逐次递减
        Map<Long, Integer> decrementByArticle = new HashMap<>();
        Set<Long> selectedIds = new HashSet<>(ids);
        for (ArticleComments comment : articleCommentMapper.getByIds(ids)) {
            // 根评论的级联删除已统计全部已审核回复，与勾选顺序无关。
            boolean root = comment.getRootId() == null || comment.getRootId() == 0;
            if (comment.getArticleId() == null || (!root && selectedIds.contains(comment.getRootId()))) {
                continue;
            }
            // 如果是根评论，级联删除所有子评论
            if (root) {
                // 只对已审核的子评论减少评论数
                Integer approvedChildCount = articleCommentMapper.countApprovedByRootId(comment.getId());
                if (approvedChildCount != null && approvedChildCount > 0) {
                    decrementByArticle.merge(comment.getArticleId(), approvedChildCount, Integer::sum);
                }
                articleCommentMapper.deleteByRootId(comment.getId());
            }
            // 只有已审核的评论才减少文章评论数
            if (comment.getIsApproved() != null && comment.getIsApproved() == 1) {
                decrementByArticle.merge(comment.getArticleId(), 1, Integer::sum);
            }
        }
        decrementByArticle.forEach(articleCommentMapper::subtractCommentCount);
        articleCommentMapper.batchDelete(ids);
    }

    /**
     * 管理员回复评论
     * @param articleCommentReplyDTO
     */
    public void adminReply(ArticleCommentReplyDTO articleCommentReplyDTO, HttpServletRequest request) {
        ArticleComments articleComments = new ArticleComments();
        BeanUtils.copyProperties(articleCommentReplyDTO, articleComments);

        // 处理Markdown内容
        if (articleCommentReplyDTO.getIsMarkdown() != null && articleCommentReplyDTO.getIsMarkdown() == 1) {
            String html = MarkdownUtil.toHtml(articleCommentReplyDTO.getContent());
            articleComments.setContentHtml(html);
        } else {
            articleComments.setContentHtml(MarkdownUtil.sanitize(articleCommentReplyDTO.getContent()));
        }

        // 设置管理员回复标识
        articleComments.setIsAdminReply(StatusConstant.ENABLE);
        articleComments.setIsApproved(StatusConstant.ENABLE);
        articleComments.setIsEdited(StatusConstant.DISABLE);
        articleComments.setIsNotice(StatusConstant.ENABLE); // 站长回复默认开启接收回复通知，访客再回复时可通知到站长
        articleComments.setNickname(websiteProperties.getTitle());

        // 捕获 IP / 地理位置 / 设备信息
        if (request != null) {
            String clientIp = IpUtil.getClientIp(request);
            Map<String, String> geoInfo = IpUtil.getGeoInfo(clientIp);
            String province = geoInfo.getOrDefault("province", "");
            String city = geoInfo.getOrDefault("city", "");
            String location = province.isEmpty() && city.isEmpty() ? null
                    : province.equals(city) ? province
                    : String.format("%s-%s", province, city).replaceAll("^-|-$", "");
            if(location != null && !location.isEmpty()) {
                articleComments.setLocation(location);
            }
            // 移动端管理 App 无浏览器 UA，改用客户端自定义头记录设备系统；浏览器端照常解析 UA
            if ("feitwnd-app".equals(request.getHeader("X-Client-Type"))) {
                String clientOs = request.getHeader("X-Client-OS");
                articleComments.setUserAgentOs(clientOs != null && !clientOs.isBlank() ? clientOs : "App");
                articleComments.setUserAgentBrowser("FeiTwnd App");
            } else {
                String userAgent = request.getHeader("User-Agent");
                articleComments.setUserAgentOs(userAgentService.getOsName(userAgent));
                articleComments.setUserAgentBrowser(userAgentService.getBrowserName(userAgent));
            }
        }

        articleCommentMapper.save(articleComments);

        // 管理员回复自动通过审核，文章评论数+1
        if (articleCommentReplyDTO.getArticleId() != null) {
            articleCommentMapper.incrementCommentCount(articleCommentReplyDTO.getArticleId());
        }

        // 检查父评论是否开启邮箱通知
        notifyParentIfNeeded(articleCommentReplyDTO.getParentId(), websiteProperties.getTitle(),
                articleCommentReplyDTO.getContent(), "comment");
    }

    // ===== 博客端方法 =====

    /**
     * 根据文章ID获取评论列表（树形结构）
     * @param articleId
     * @return
     */
    public List<ArticleCommentVO> getCommentTree(Long articleId, Long visitorId) {
        List<ArticleCommentVO> allComments = articleCommentMapper.getApprovedByArticleId(articleId, visitorId);
        // 构建树形结构：根评论（rootId为null或0）作为一级，其余挂到根评论下
        List<ArticleCommentVO> rootComments = new ArrayList<>();
        Map<Long, ArticleCommentVO> commentMap = allComments.stream()
                .collect(Collectors.toMap(ArticleCommentVO::getId, c -> c));

        for (ArticleCommentVO comment : allComments) {
            if (comment.getRootId() == null || comment.getRootId() == 0) {
                // 根评论
                comment.setChildren(new ArrayList<>());
                rootComments.add(comment);
            } else {
                // 子评论，挂到根评论下
                ArticleCommentVO rootComment = commentMap.get(comment.getRootId());
                if (rootComment != null) {
                    if (rootComment.getChildren() == null) {
                        rootComment.setChildren(new ArrayList<>());
                    }
                    rootComment.getChildren().add(comment);
                }
            }
        }
        return rootComments;
    }

    /**
     * 提交评论（添加评论/回复评论）
     * @param articleCommentDTO
     */
    @Transactional
    public void submitComment(ArticleCommentDTO articleCommentDTO, HttpServletRequest request) {
        // 1. 校验验证码
        if (articleCommentDTO.getCaptchaId() == null || articleCommentDTO.getCaptchaAnswer() == null) {
            throw new ValidationException("请输入验证码");
        }
        if (!captchaService.verify(articleCommentDTO.getCaptchaId(), articleCommentDTO.getCaptchaAnswer())) {
            throw new ValidationException("验证码错误，请重新计算");
        }

        // 2. 校验邮箱或QQ号
        validateEmailOrQq(articleCommentDTO.getEmailOrQq());

        // 2. 创建评论实体
        ArticleComments articleComments = new ArticleComments();
        BeanUtils.copyProperties(articleCommentDTO, articleComments);

        // 3. 处理Markdown内容
        if (articleCommentDTO.getIsMarkdown() != null && articleCommentDTO.getIsMarkdown() == 1) {
            String html = MarkdownUtil.toHtml(articleCommentDTO.getContent());
            articleComments.setContentHtml(html);
        } else {
            articleComments.setContentHtml(MarkdownUtil.sanitize(articleCommentDTO.getContent()));
        }

        // 4. 设置访客ID
        Long visitorId = articleCommentDTO.getVisitorId();
        articleComments.setVisitorId(visitorId);

        // 5. 获取IP地址信息
        String clientIp = IpUtil.getClientIp(request);
        Map<String, String> geoInfo = IpUtil.getGeoInfo(clientIp);
        String province = geoInfo.getOrDefault("province", "");
        String city = geoInfo.getOrDefault("city", "");
        String location = province.isEmpty() && city.isEmpty() ? null
                : province.equals(city) ? province
                : String.format("%s-%s", province, city).replaceAll("^-|-$", "");
        if(location != null && !location.isEmpty()) {
            articleComments.setLocation(location);
        }

        // 6. 解析UserAgent
        String userAgent = request.getHeader("User-Agent");
        String osName = userAgentService.getOsName(userAgent);
        String browserName = userAgentService.getBrowserName(userAgent);
        articleComments.setUserAgentOs(osName);
        articleComments.setUserAgentBrowser(browserName);

        // 7. 设置默认值
        articleComments.setIsApproved(0);
        articleComments.setIsEdited(0);
        articleComments.setIsAdminReply(0);

        // 8. 保存到数据库
        articleCommentMapper.save(articleComments);

        // 9. 评论数不在提交时+1，改为审核通过时+1（见 batchApprove）

        // 10. 检查父评论是否开启邮箱通知
        if (articleCommentDTO.getParentId() != null) {
            notifyParentIfNeeded(articleCommentDTO.getParentId(),
                    articleCommentDTO.getNickname(), articleCommentDTO.getContent(), "comment");
        }

        notifyAdminIfNeeded(articleCommentDTO.getParentId(), articleCommentDTO.getNickname(),
                articleCommentDTO.getContent(), articleCommentDTO.getArticleId());

        // 不打印实体：其中含访客邮箱/QQ
        log.info("访客提交文章评论成功: id={}, articleId={}", articleComments.getId(), articleComments.getArticleId());
    }

    /**
     * 访客编辑评论
     */
    public void editComment(ArticleCommentEditDTO editDTO) {
        ArticleComments comment = articleCommentMapper.getById(editDTO.getId());
        // 不存在与非本人统一提示，避免借差异探测他人内容是否存在；
        // 管理员回复的 visitor_id 为空，用 Objects.equals 避免空指针
        if (comment == null || !Objects.equals(comment.getVisitorId(), editDTO.getVisitorId())) {
            throw new ValidationException("评论不存在或无权编辑");
        }

        ArticleComments updateComment = new ArticleComments();
        updateComment.setId(editDTO.getId());
        updateComment.setContent(editDTO.getContent());

        if (editDTO.getIsMarkdown() != null && editDTO.getIsMarkdown() == 1) {
            updateComment.setContentHtml(MarkdownUtil.toHtml(editDTO.getContent()));
        } else {
            updateComment.setContentHtml(MarkdownUtil.sanitize(editDTO.getContent()));
        }

        articleCommentMapper.updateContent(updateComment);
        log.info("访客编辑评论成功: id={}, visitorId={}", editDTO.getId(), editDTO.getVisitorId());
    }

    /**
     * 访客删除评论
     */
    @Transactional
    public void visitorDeleteComment(Long id, Long visitorId) {
        ArticleComments comment = articleCommentMapper.getById(id);
        // 不存在与非本人统一提示，避免借差异探测他人内容是否存在；
        // 管理员回复的 visitor_id 为空，用 Objects.equals 避免空指针
        if (comment == null || !Objects.equals(comment.getVisitorId(), visitorId)) {
            throw new ValidationException("评论不存在或无权删除");
        }

        // 如果是根评论，级联删除所有子评论
        if (comment.getRootId() == null || comment.getRootId() == 0) {
            // 只对已审核的子评论减少评论数
            Integer approvedChildCount = articleCommentMapper.countApprovedByRootId(id);
            if (approvedChildCount != null && approvedChildCount > 0) {
                articleCommentMapper.subtractCommentCount(comment.getArticleId(), approvedChildCount);
            }
            Integer totalChildCount = articleCommentMapper.countByRootId(id);
            if (totalChildCount != null && totalChildCount > 0) {
                articleCommentMapper.deleteByRootId(id);
            }
        }

        articleCommentMapper.deleteById(id);
        // 只有已审核的评论才减少文章评论数
        if (comment.getIsApproved() != null && comment.getIsApproved() == 1) {
            articleCommentMapper.decrementCommentCount(comment.getArticleId());
        }
        log.info("访客删除评论成功: id={}, visitorId={}", id, visitorId);
    }

    /**
     * 检查父评论是否开启邮箱通知，如果是则发送通知邮件。
     * 父评论为站长回复时，通知站长邮箱；否则按访客开启的邮箱通知设置发送
     */
    private void notifyParentIfNeeded(Long parentId, String replyNickname, String replyContent, String type) {
        if (parentId == null) {
            return;
        }
        try {
            ArticleComments parentComment = articleCommentMapper.getById(parentId);
            if (parentComment == null) {
                return;
            }
            // 父评论是站长回复：站长默认开启接收回复通知，访客回复站长时通知站长邮箱（与普通用户通知形式一致）
            if (StatusConstant.ENABLE.equals(parentComment.getIsAdminReply())) {
                String adminEmail = emailProperties.getAdminNotifyTo();
                if (adminEmail != null && !adminEmail.isBlank()) {
                    asyncEmailService.sendReplyNotificationAsync(
                            adminEmail,
                            parentComment.getNickname(),
                            parentComment.getContent(),
                            replyNickname,
                            replyContent,
                            type
                    );
                }
                return;
            }
            if (parentComment.getIsNotice() != null
                    && parentComment.getIsNotice() == 1
                    && parentComment.getEmailOrQq() != null) {
                String emailOrQq = parentComment.getEmailOrQq().trim();
                String email;
                if (emailOrQq.contains("@")) {
                    // 本身就是邮箱，直接使用
                    email = emailOrQq;
                } else if (emailOrQq.matches("^[1-9]\\d{4,10}$")) {
                    // QQ 号，拼接 @qq.com 构造邮箱地址
                    email = emailOrQq + "@qq.com";
                } else {
                    return; // 格式不识别，跳过
                }
                asyncEmailService.sendReplyNotificationAsync(
                        email,
                        parentComment.getNickname(),
                        parentComment.getContent(),
                        replyNickname,
                        replyContent,
                        type
                );
            }
        } catch (Exception e) {
            log.error("发送评论回复通知邮件异常: parentId={}, ex={}", parentId, e.getMessage());
        }
    }

    /**
     * 根评论（无父评论）时通知站长有新评论；回复场景由 notifyParentIfNeeded 统一发送回复通知，避免重复
     * @param articleId 文章ID，用于在通知邮件中展示文章标题
     */
    private void notifyAdminIfNeeded(Long parentId, String nickname, String content, Long articleId) {
        if (parentId == null) {
            // 查询文章标题，通知站长时说明来自哪篇文章
            String articleTitle = null;
            if (articleId != null) {
                Articles article = articleMapper.getById(articleId);
                if (article != null) {
                    articleTitle = article.getTitle();
                }
            }
            asyncEmailService.sendAdminContentNotificationAsync("comment", nickname, content, articleTitle);
        }
    }

    /**
     * 校验邮箱或QQ号格式
     */
    private void validateEmailOrQq(String emailOrQq) {
        if (emailOrQq == null || emailOrQq.isEmpty()) {
            throw new ValidationException("请输入邮箱或QQ号");
        }
        String emailRegex = "^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$";
        String qqRegex = "^[1-9]\\d{4,10}$";
        if (!emailOrQq.matches(emailRegex) && !emailOrQq.matches(qqRegex)) {
            throw new ValidationException("邮箱或QQ号格式不正确");
        }
    }
}
