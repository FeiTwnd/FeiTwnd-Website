package cc.feitwnd.service.rss.impl;

import cc.feitwnd.constant.MessageConstant;
import cc.feitwnd.dto.RssSubscriptionDTO;
import cc.feitwnd.dto.RssSubscriptionPageQueryDTO;
import cc.feitwnd.entity.RssSubscriptions;
import cc.feitwnd.exception.BaseException;
import cc.feitwnd.exception.RssSubscriptionException;
import cc.feitwnd.mapper.RssSubscriptionMapper;
import cc.feitwnd.result.PageResult;
import cc.feitwnd.service.rss.RssSubscriptionService;
import cc.feitwnd.vo.RssSubscriptionStatusVO;
import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import cc.feitwnd.properties.WebsiteProperties;
import cc.feitwnd.service.email.AsyncEmailService;
import cc.feitwnd.utils.MaskUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
public class RssSubscriptionServiceImpl implements RssSubscriptionService {

    public static final String RESULT_PENDING = "PENDING";
    public static final String RESULT_UPDATED = "UPDATED";

    /** 待确认订阅，key 为 prefix + 令牌 */
    private static final String KEY_PENDING = "rss:pending:";
    /** 同一邮箱确认邮件的发送冷却 */
    private static final String KEY_CONFIRM_COOLDOWN = "rss:confirm_cooldown:";
    private static final int PENDING_TTL_HOURS = 24;
    private static final int CONFIRM_COOLDOWN_MINUTES = 10;
    private static final Pattern TOKEN_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{43}$");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @Autowired
    private RssSubscriptionMapper rssSubscriptionMapper;
    @Autowired
    @Qualifier("redisTemplate")
    private RedisTemplate redisTemplate;
    @Autowired
    private AsyncEmailService asyncEmailService;
    @Autowired
    private WebsiteProperties websiteProperties;

    /**
     * 提交RSS订阅（双重确认第一步）
     * <p>
     * 不直接生效：邮箱只有在收件人点击确认链接后才会进入订阅名单，
     * 防止任何人把第三方邮箱灌进名单、在每次发文时消耗站长的 SMTP 额度。
     * 为避免借此探测某邮箱是否已订阅，除"本人修改昵称"外一律返回待确认。
     * @param rssSubscriptionDTO 订阅参数（visitorId 已由服务端身份覆盖）
     * @return UPDATED：本人已订阅该邮箱，昵称已直接更新；PENDING：已发送确认邮件或静默忽略
     */
    public String addSubscription(RssSubscriptionDTO rssSubscriptionDTO) {
        String email = rssSubscriptionDTO.getEmail().trim();
        RssSubscriptions existing = rssSubscriptionMapper.getByEmail(email);

        // 同一访客、同一邮箱且已激活：只是修改昵称，邮箱归属已验证过，直接更新
        if (existing != null && existing.getIsActive() == 1
                && Objects.equals(existing.getVisitorId(), rssSubscriptionDTO.getVisitorId())) {
            existing.setNickname(rssSubscriptionDTO.getNickname());
            rssSubscriptionMapper.update(existing);
            return RESULT_UPDATED;
        }
        // 已被其他访客订阅：静默忽略，与正常提交的响应一致
        if (existing != null && existing.getIsActive() == 1) {
            log.info("RSS订阅：邮箱已被其他访客订阅，静默忽略, visitorId={}", rssSubscriptionDTO.getVisitorId());
            return RESULT_PENDING;
        }
        // 同一邮箱冷却期内不重复发信，防止借确认邮件对第三方邮箱轰炸
        String cooldownKey = KEY_CONFIRM_COOLDOWN + email.toLowerCase();
        Boolean firstSend = redisTemplate.opsForValue()
                .setIfAbsent(cooldownKey, "1", CONFIRM_COOLDOWN_MINUTES, TimeUnit.MINUTES);
        if (!Boolean.TRUE.equals(firstSend)) {
            log.info("RSS订阅：确认邮件冷却中，静默忽略, visitorId={}", rssSubscriptionDTO.getVisitorId());
            return RESULT_PENDING;
        }

        String token = generateToken();
        RssSubscriptionDTO pending = RssSubscriptionDTO.builder()
                .visitorId(rssSubscriptionDTO.getVisitorId())
                .nickname(rssSubscriptionDTO.getNickname())
                .email(email)
                .build();
        redisTemplate.opsForValue().set(KEY_PENDING + token, pending, PENDING_TTL_HOURS, TimeUnit.HOURS);

        String confirmUrl = websiteProperties.getBlog() + "/rss/confirm?token=" + token;
        asyncEmailService.sendRssConfirmEmailAsync(email, rssSubscriptionDTO.getNickname(), confirmUrl);
        return RESULT_PENDING;
    }

    /**
     * 确认RSS订阅（双重确认第二步）
     * <p>
     * 令牌一次性使用；确认时若该访客已有其他邮箱的订阅（即更换邮箱），旧订阅同时失效
     * @param token 确认邮件中的令牌
     */
    @Transactional
    public void confirmSubscription(String token) {
        if (token == null || !TOKEN_PATTERN.matcher(token).matches()) {
            throw new RssSubscriptionException(MessageConstant.RSS_CONFIRM_INVALID);
        }
        Object value = redisTemplate.opsForValue().getAndDelete(KEY_PENDING + token);
        if (!(value instanceof RssSubscriptionDTO pending)) {
            throw new RssSubscriptionException(MessageConstant.RSS_CONFIRM_INVALID);
        }

        // 更换邮箱：先停用该访客原有的其他订阅
        RssSubscriptions previous = rssSubscriptionMapper.getActiveByVisitorId(pending.getVisitorId());
        if (previous != null && !previous.getEmail().equalsIgnoreCase(pending.getEmail())) {
            previous.setIsActive(0);
            previous.setUnSubscribeTime(LocalDateTime.now());
            rssSubscriptionMapper.update(previous);
        }

        RssSubscriptions existing = rssSubscriptionMapper.getByEmail(pending.getEmail());
        if (existing != null) {
            // 邮箱归属以本次确认为准：重新激活并归到确认时提交的访客名下
            existing.setVisitorId(pending.getVisitorId());
            existing.setNickname(pending.getNickname());
            existing.setIsActive(1);
            existing.setSubscribeTime(LocalDateTime.now());
            existing.setUnSubscribeTime(null);
            rssSubscriptionMapper.update(existing);
        } else {
            rssSubscriptionMapper.insert(RssSubscriptions.builder()
                    .visitorId(pending.getVisitorId())
                    .nickname(pending.getNickname())
                    .email(pending.getEmail())
                    .isActive(1)
                    .subscribeTime(LocalDateTime.now())
                    .build());
        }
        log.info("RSS订阅已确认: visitorId={}, email={}", pending.getVisitorId(), MaskUtil.email(pending.getEmail()));
    }

    /**
     * 生成确认令牌：32 字节安全随机数，URL 安全的 Base64 编码
     */
    private String generateToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * 分页查询RSS订阅列表
     * @param rssSubscriptionPageQueryDTO
     * @return
     */
    public PageResult pageQuery(RssSubscriptionPageQueryDTO rssSubscriptionPageQueryDTO) {
        PageHelper.startPage(rssSubscriptionPageQueryDTO.getPage(), rssSubscriptionPageQueryDTO.getPageSize());
        Page<RssSubscriptions> page = rssSubscriptionMapper.pageQuery(rssSubscriptionPageQueryDTO);
        long total = page.getTotal();
        List<RssSubscriptions> records = page.getResult();
        return new PageResult(total, records);
    }

    /**
     * 更新RSS订阅
     * @param rssSubscriptions
     */
    public void updateSubscription(RssSubscriptions rssSubscriptions) {
        rssSubscriptionMapper.update(rssSubscriptions);
    }

    /**
     * 批量删除RSS订阅
     * @param ids
     */
    public void batchDelete(List<Long> ids) {
        rssSubscriptionMapper.batchDelete(ids);
    }

    /**
     * 根据ID查询RSS订阅
     * @param id
     * @return
     */
    public RssSubscriptions getById(Long id) {
        return rssSubscriptionMapper.getById(id);
    }

    /**
     * 获取所有激活的订阅
     * @return
     */
    public List<RssSubscriptions> getAllActiveSubscriptions() {
        return rssSubscriptionMapper.getAllActiveSubscriptions();
    }

    /**
     * 根据邮箱取消订阅（管理端使用）
     * @param email
     */
    public void unsubscribeByEmail(String email) {
        RssSubscriptions subscription = rssSubscriptionMapper.getByEmail(email);
        if (subscription == null) {
            throw new RssSubscriptionException(MessageConstant.RssNotFound);
        }
        if (subscription.getIsActive() == 0) {
            throw new RssSubscriptionException(MessageConstant.RssNotFound);
        }
        subscription.setIsActive(0);
        subscription.setUnSubscribeTime(LocalDateTime.now());
        rssSubscriptionMapper.update(subscription);
    }

    /**
     * 根据访客ID取消订阅（访客端使用，需token验证）
     * @param visitorId
     */
    public void unsubscribeByVisitorId(Long visitorId) {
        RssSubscriptions subscription = rssSubscriptionMapper.getActiveByVisitorId(visitorId);
        if (subscription == null) {
            throw new RssSubscriptionException(MessageConstant.RssNotFound);
        }
        subscription.setIsActive(0);
        subscription.setUnSubscribeTime(LocalDateTime.now());
        rssSubscriptionMapper.update(subscription);
    }

    /**
     * 检查访客是否已订阅
     */
    public boolean hasSubscribed(Long visitorId) {
        if (visitorId == null) return false;
        return rssSubscriptionMapper.hasActiveByVisitorId(visitorId);
    }

    /**
     * 获取访客订阅详情
     */
    public RssSubscriptionStatusVO getSubscriptionStatus(Long visitorId) {
        if (visitorId == null) {
            return RssSubscriptionStatusVO.builder().subscribed(false).build();
        }
        RssSubscriptions sub = rssSubscriptionMapper.getActiveByVisitorId(visitorId);
        if (sub == null) {
            return RssSubscriptionStatusVO.builder().subscribed(false).build();
        }
        return RssSubscriptionStatusVO.builder()
                .subscribed(true)
                .nickname(sub.getNickname())
                .email(sub.getEmail())
                .build();
    }
}
