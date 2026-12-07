package cc.feitwnd.service.email.impl;

import cc.feitwnd.utils.MaskUtil;
import cc.feitwnd.service.email.AsyncEmailService;
import cc.feitwnd.service.email.EmailService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * 异步邮件服务实现（独立 Service 保证 @Async 代理生效）
 */
@Service
@Slf4j
public class AsyncEmailServiceImpl implements AsyncEmailService {

    @Autowired
    private EmailService emailService;

    /**
     * 异步发送评论/留言回复通知邮件
     */
    @Async("taskExecutor")
    public void sendReplyNotificationAsync(String toEmail, String parentNickname, String parentContent,
                                           String replyNickname, String replyContent, String type) {
        try {
            emailService.sendReplyNotification(toEmail, parentNickname, parentContent,
                    replyNickname, replyContent, type);
        } catch (Exception e) {
            log.error("异步发送回复通知邮件失败: to={}, type={}, ex={}", MaskUtil.email(toEmail), type, e.getMessage());
        }
    }

    @Async("taskExecutor")
    public void sendAdminContentNotificationAsync(String type, String nickname, String content, String articleTitle) {
        try {
            emailService.sendAdminContentNotification(type, nickname, content, articleTitle);
        } catch (Exception e) {
            log.error("异步发送站长内容通知邮件失败: type={}, ex={}", type, e.getMessage());
        }
    }

    /**
     * 异步发送新文章通知邮件
     */
    @Async("taskExecutor")
    public void sendNewArticleNotificationAsync(String toEmail, String nickname, String articleTitle,
                                                String articleSummary, String articleUrl) {
        try {
            emailService.sendNewArticleNotification(toEmail, nickname, articleTitle, articleSummary, articleUrl);
        } catch (Exception e) {
            log.error("异步发送新文章通知邮件失败: to={}, title={}, ex={}", MaskUtil.email(toEmail), articleTitle, e.getMessage());
        }
    }

    /**
     * 异步发送管理端登录验证码邮件
     */
    @Async("taskExecutor")
    public void sendVerifyCodeAsync(String toEmail, String code) {
        try {
            emailService.sendVerifyCode(toEmail, code);
        } catch (Exception e) {
            log.error("异步发送验证码邮件失败: to={}, ex={}", MaskUtil.email(toEmail), e.getMessage());
        }
    }

    /**
     * 异步发送 RSS 订阅确认邮件
     */
    @Async("taskExecutor")
    public void sendRssConfirmEmailAsync(String toEmail, String nickname, String confirmUrl) {
        try {
            emailService.sendRssConfirmEmail(toEmail, nickname, confirmUrl);
        } catch (Exception e) {
            log.error("异步发送RSS订阅确认邮件失败: to={}, ex={}", MaskUtil.email(toEmail), e.getMessage());
        }
    }
}
