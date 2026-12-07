package cc.feitwnd.service.message.impl;

import cc.feitwnd.constant.MessageConstant;
import cc.feitwnd.constant.StatusConstant;
import cc.feitwnd.dto.MessageDTO;
import cc.feitwnd.dto.MessageEditDTO;
import cc.feitwnd.dto.MessagePageQueryDTO;
import cc.feitwnd.dto.MessageReplyDTO;
import cc.feitwnd.entity.Messages;
import cc.feitwnd.exception.ValidationException;
import cc.feitwnd.mapper.MessageMapper;
import cc.feitwnd.properties.EmailProperties;
import cc.feitwnd.properties.WebsiteProperties;
import cc.feitwnd.result.PageResult;
import cc.feitwnd.service.email.AsyncEmailService;
import cc.feitwnd.service.auth.CaptchaService;
import cc.feitwnd.service.message.MessageService;
import cc.feitwnd.service.visitor.UserAgentService;
import cc.feitwnd.utils.IpUtil;
import cc.feitwnd.utils.MarkdownUtil;
import cc.feitwnd.vo.MessageVO;
import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Objects;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 留言服务实现
 */
@Slf4j
@Service
public class MessageServiceImpl implements MessageService {

    @Autowired
    private MessageMapper messageMapper;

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

    // 邮箱正则
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[a-zA-Z0-9_+&*-]+(?:\\.[a-zA-Z0-9_+&*-]+)*@(?:[a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,7}$"
    );

    // QQ号正则 (5-11位数字)
    private static final Pattern QQ_PATTERN = Pattern.compile("^[1-9][0-9]{4,10}$");

    /**
     * 访客提交留言
     * @param messageDTO
     * @param request
     */
    public void submitMessage(MessageDTO messageDTO, HttpServletRequest request) {
        // 1. 校验验证码
        if (messageDTO.getCaptchaId() == null || messageDTO.getCaptchaAnswer() == null) {
            throw new ValidationException("请输入验证码");
        }
        if (!captchaService.verify(messageDTO.getCaptchaId(), messageDTO.getCaptchaAnswer())) {
            throw new ValidationException("验证码错误，请重新计算");
        }

        // 2. 校验邮箱或QQ号
        validateEmailOrQq(messageDTO.getEmailOrQq());

        // 3. 创建留言实体
        Messages messages = new Messages();
        BeanUtils.copyProperties(messageDTO, messages);

        // 4. 处理Markdown内容
        if (messageDTO.getIsMarkdown() != null && messageDTO.getIsMarkdown() == 1) {
            // 如果是Markdown，转换为HTML（已包含XSS防护）
            String html = MarkdownUtil.toHtml(messageDTO.getContent());
            messages.setContentHtml(html);
        } else {
            // 非Markdown内容也需XSS清洗
            messages.setContentHtml(MarkdownUtil.sanitize(messageDTO.getContent()));
        }

        // 5. 设置访客ID（已由Controller层验证）
        Long visitorId = messageDTO.getVisitorId();
        messages.setVisitorId(visitorId);

        // 6. 获取IP地址信息
        String clientIp = IpUtil.getClientIp(request);
        Map<String, String> geoInfo = IpUtil.getGeoInfo(clientIp);
        // 拼接地址: 省份-城市
        String province = geoInfo.getOrDefault("province", "");
        String city = geoInfo.getOrDefault("city", "");
        String location = province.isEmpty() && city.isEmpty() ? null
                : province.equals(city) ? province
                : String.format("%s-%s", province, city).replaceAll("^-|-$", "");
        if(location != null && !location.isEmpty()) {
            messages.setLocation(location);
        }

        // 7. 解析UserAgent
        String userAgent = request.getHeader("User-Agent");
        String osName = userAgentService.getOsName(userAgent);
        String browserName = userAgentService.getBrowserName(userAgent);
        messages.setUserAgentOs(osName);
        messages.setUserAgentBrowser(browserName);

        // 8. 设置默认值
        messages.setIsApproved(0); // 默认未审核
        messages.setIsEdited(0);   // 默认未编辑
        messages.setCreateTime(LocalDateTime.now());
        messages.setUpdateTime(LocalDateTime.now());

        // 9. 保存到数据库
        messageMapper.save(messages);

        // 10. 检查父留言是否开启邮箱通知
        if (messageDTO.getParentId() != null) {
            notifyParentIfNeeded(messageDTO.getParentId(),
                    messageDTO.getNickname(), messageDTO.getContent(), "message");
        }

        notifyAdminIfNeeded(messageDTO.getParentId(), messageDTO.getNickname(), messageDTO.getContent());

        // 不打印实体：其中含访客邮箱/QQ
        log.info("访客提交留言成功: id={}", messages.getId());
    }

    /**
     * 校验邮箱或QQ号
     * @param emailOrQq
     */
    private void validateEmailOrQq(String emailOrQq) {
        if (emailOrQq == null || emailOrQq.trim().isEmpty()) {
            throw new ValidationException(MessageConstant.EMAIL_OR_QQ_REQUIRED);
        }

        emailOrQq = emailOrQq.trim();

        // 先判断是否是QQ号
        if (QQ_PATTERN.matcher(emailOrQq).matches()) {
            return; // QQ号格式正确
        }

        // 再判断是否是邮箱
        if (EMAIL_PATTERN.matcher(emailOrQq).matches()) {
            return; // 邮箱格式正确
        }

        // 都不匹配，抛出异常
        // 判断更像QQ号还是邮箱
        if (emailOrQq.matches("^[0-9]+$")) {
            throw new ValidationException(MessageConstant.INVALID_QQ_FORMAT);
        } else {
            throw new ValidationException(MessageConstant.INVALID_EMAIL_FORMAT);
        }
    }

    /**
     * 分页查询留言
     * @param messagePageQueryDTO
     * @return
     */
    public PageResult pageQuery(MessagePageQueryDTO messagePageQueryDTO) {
        PageHelper.startPage(messagePageQueryDTO.getPage(), messagePageQueryDTO.getPageSize());
        Page<Messages> page = (Page<Messages>) messageMapper.pageQuery(messagePageQueryDTO);
        return new PageResult(page.getTotal(), page.getResult());
    }

    /**
     * 批量审核留言
     * @param ids
     */
    public void batchApprove(List<Long> ids) {
        messageMapper.batchApprove(ids);
    }

    /**
     * 批量删除留言
     * @param ids
     */
    @Transactional
    public void batchDelete(List<Long> ids) {
        // 如果是根留言，级联删除所有子留言
        for (Long id : ids) {
            Messages message = messageMapper.getById(id);
            if (message != null && (message.getRootId() == null || message.getRootId() == 0)) {
                Integer childCount = messageMapper.countByRootId(id);
                if (childCount != null && childCount > 0) {
                    messageMapper.deleteByRootId(id);
                }
            }
        }
        messageMapper.batchDelete(ids);
    }

    /**
     * 管理员回复留言
     * @param messageReplyDTO
     */
    public void adminReply(MessageReplyDTO messageReplyDTO, HttpServletRequest request) {
        // 1. 创建留言实体
        Messages messages = new Messages();
        BeanUtils.copyProperties(messageReplyDTO, messages);

        // 2. 处理Markdown内容
        if (messageReplyDTO.getIsMarkdown() != null && messageReplyDTO.getIsMarkdown() == 1) {
            String html = MarkdownUtil.toHtml(messageReplyDTO.getContent());
            messages.setContentHtml(html);
        } else {
            messages.setContentHtml(MarkdownUtil.sanitize(messageReplyDTO.getContent()));
        }

        // 3. 设置管理员回复标识
        messages.setIsAdminReply(StatusConstant.ENABLE);
        messages.setIsApproved(StatusConstant.ENABLE); // 管理员回复自动审核通过
        messages.setIsEdited(StatusConstant.DISABLE);
        messages.setIsNotice(StatusConstant.ENABLE); // 站长回复默认开启接收回复通知，访客再回复时可通知到站长
        messages.setNickname(websiteProperties.getTitle());
        messages.setCreateTime(LocalDateTime.now());
        messages.setUpdateTime(LocalDateTime.now());

        // 4. 捕获 IP / 地理位置 / 设备信息
        if (request != null) {
            String clientIp = IpUtil.getClientIp(request);
            Map<String, String> geoInfo = IpUtil.getGeoInfo(clientIp);
            String province = geoInfo.getOrDefault("province", "");
            String city = geoInfo.getOrDefault("city", "");
            String location = province.isEmpty() && city.isEmpty() ? null
                    : province.equals(city) ? province
                    : String.format("%s-%s", province, city).replaceAll("^-|-$", "");
            if(location != null && !location.isEmpty()) {
                messages.setLocation(location);
            }
            // 移动端管理 App 无浏览器 UA，改用客户端自定义头记录设备系统；浏览器端照常解析 UA
            if ("feitwnd-app".equals(request.getHeader("X-Client-Type"))) {
                String clientOs = request.getHeader("X-Client-OS");
                messages.setUserAgentOs(clientOs != null && !clientOs.isBlank() ? clientOs : "App");
                messages.setUserAgentBrowser("FeiTwnd App");
            } else {
                String userAgent = request.getHeader("User-Agent");
                messages.setUserAgentOs(userAgentService.getOsName(userAgent));
                messages.setUserAgentBrowser(userAgentService.getBrowserName(userAgent));
            }
        }

        // 5. 保存到数据库
        messageMapper.save(messages);

        // 6. 检查父留言是否开启邮箱通知
        notifyParentIfNeeded(messageReplyDTO.getParentId(), websiteProperties.getTitle(),
                messageReplyDTO.getContent(), "message");

        log.info("管理员回复留言成功: parentId={}, content={}", messageReplyDTO.getParentId(), messageReplyDTO.getContent());
    }

    // ===== 博客端方法 =====

    public List<MessageVO> getMessageTree(Long visitorId) {
        List<MessageVO> allMessages = messageMapper.getApprovedList(visitorId);
        // 构建树形结构：根留言（rootId为null或0）作为一级，其余挂到根留言下
        List<MessageVO> rootMessages = new ArrayList<>();
        Map<Long, MessageVO> messageMap = allMessages.stream()
                .collect(Collectors.toMap(MessageVO::getId, m -> m));

        for (MessageVO msg : allMessages) {
            if (msg.getRootId() == null || msg.getRootId() == 0) {
                msg.setChildren(new ArrayList<>());
                rootMessages.add(msg);
            } else {
                MessageVO rootMsg = messageMap.get(msg.getRootId());
                if (rootMsg != null) {
                    if (rootMsg.getChildren() == null) {
                        rootMsg.setChildren(new ArrayList<>());
                    }
                    rootMsg.getChildren().add(msg);
                }
            }
        }
        return rootMessages;
    }

    /**
     * 访客编辑留言
     */
    public void editMessage(MessageEditDTO editDTO) {
        Messages message = messageMapper.getById(editDTO.getId());
        // 不存在与非本人统一提示，避免借差异探测他人内容是否存在；
        // 管理员回复的 visitor_id 为空，用 Objects.equals 避免空指针
        if (message == null || !Objects.equals(message.getVisitorId(), editDTO.getVisitorId())) {
            throw new ValidationException("留言不存在或无权编辑");
        }

        Messages updateMessage = new Messages();
        updateMessage.setId(editDTO.getId());
        updateMessage.setContent(editDTO.getContent());

        if (editDTO.getIsMarkdown() != null && editDTO.getIsMarkdown() == 1) {
            updateMessage.setContentHtml(MarkdownUtil.toHtml(editDTO.getContent()));
        } else {
            updateMessage.setContentHtml(MarkdownUtil.sanitize(editDTO.getContent()));
        }

        messageMapper.updateContent(updateMessage);
        log.info("访客编辑留言成功: id={}, visitorId={}", editDTO.getId(), editDTO.getVisitorId());
    }

    /**
     * 访客删除留言
     */
    @Transactional
    public void visitorDeleteMessage(Long id, Long visitorId) {
        Messages message = messageMapper.getById(id);
        // 不存在与非本人统一提示，避免借差异探测他人内容是否存在；
        // 管理员回复的 visitor_id 为空，用 Objects.equals 避免空指针
        if (message == null || !Objects.equals(message.getVisitorId(), visitorId)) {
            throw new ValidationException("留言不存在或无权删除");
        }

        // 如果是根留言，级联删除所有子留言
        if (message.getRootId() == null || message.getRootId() == 0) {
            Integer childCount = messageMapper.countByRootId(id);
            if (childCount != null && childCount > 0) {
                messageMapper.deleteByRootId(id);
            }
        }

        messageMapper.deleteById(id);
        log.info("访客删除留言成功: id={}, visitorId={}", id, visitorId);
    }

    /**
     * 检查父留言是否开启邮箱通知，如果是则发送通知邮件。
     * 父留言为站长回复时，通知站长邮箱；否则按访客开启的邮箱通知设置发送
     */
    private void notifyParentIfNeeded(Long parentId, String replyNickname, String replyContent, String type) {
        if (parentId == null) {
            return;
        }
        try {
            Messages parentMessage = messageMapper.getById(parentId);
            if (parentMessage == null) {
                return;
            }
            // 父留言是站长回复：站长默认开启接收回复通知，访客回复站长时通知站长邮箱（与普通用户通知形式一致）
            if (StatusConstant.ENABLE.equals(parentMessage.getIsAdminReply())) {
                String adminEmail = emailProperties.getAdminNotifyTo();
                if (adminEmail != null && !adminEmail.isBlank()) {
                    asyncEmailService.sendReplyNotificationAsync(
                            adminEmail,
                            parentMessage.getNickname(),
                            parentMessage.getContent(),
                            replyNickname,
                            replyContent,
                            type
                    );
                }
                return;
            }
            if (parentMessage.getIsNotice() != null
                    && parentMessage.getIsNotice() == 1
                    && parentMessage.getEmailOrQq() != null) {
                String emailOrQq = parentMessage.getEmailOrQq().trim();
                String email;
                if (emailOrQq.contains("@")) {
                    // 本身就是邮箱，直接使用
                    email = emailOrQq;
                } else if (emailOrQq.matches("^[1-9]\\d{4,10}$")) {
                    // QQ 号，拼接 @qq.com 构造邮箱地址
                    email = emailOrQq + "@qq.com";
                } else {
                    return; // 格式不评别，跳过
                }
                asyncEmailService.sendReplyNotificationAsync(
                        email,
                        parentMessage.getNickname(),
                        parentMessage.getContent(),
                        replyNickname,
                        replyContent,
                        type
                );
            }
        } catch (Exception e) {
            log.error("发送留言回复通知邮件异常: parentId={}, ex={}", parentId, e.getMessage());
        }
    }

    /**
     * 根留言（无父留言）时通知站长有新留言；回复场景由 notifyParentIfNeeded 统一发送回复通知，避免重复
     */
    private void notifyAdminIfNeeded(Long parentId, String nickname, String content) {
        if (parentId == null) {
            // 留言无关联文章，文章标题传 null
            asyncEmailService.sendAdminContentNotificationAsync("message", nickname, content, null);
        }
    }
}
