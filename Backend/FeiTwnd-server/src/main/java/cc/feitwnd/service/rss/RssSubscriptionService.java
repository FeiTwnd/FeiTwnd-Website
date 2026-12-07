package cc.feitwnd.service.rss;

import cc.feitwnd.dto.RssSubscriptionDTO;
import cc.feitwnd.dto.RssSubscriptionPageQueryDTO;
import cc.feitwnd.entity.RssSubscriptions;
import cc.feitwnd.result.PageResult;
import cc.feitwnd.vo.RssSubscriptionStatusVO;

import java.util.List;

public interface RssSubscriptionService {
    /**
     * 提交RSS订阅（双重确认第一步，发送确认邮件）
     * @param rssSubscriptionDTO 订阅参数
     * @return UPDATED：昵称已直接更新；PENDING：等待邮件确认
     */
    String addSubscription(RssSubscriptionDTO rssSubscriptionDTO);

    /**
     * 确认RSS订阅（双重确认第二步）
     * @param token 确认邮件中的一次性令牌
     */
    void confirmSubscription(String token);

    /**
     * 分页查询RSS订阅列表
     * @param rssSubscriptionPageQueryDTO
     * @return
     */
    PageResult pageQuery(RssSubscriptionPageQueryDTO rssSubscriptionPageQueryDTO);

    /**
     * 更新RSS订阅
     * @param rssSubscriptions
     */
    void updateSubscription(RssSubscriptions rssSubscriptions);

    /**
     * 批量删除RSS订阅
     * @param ids
     */
    void batchDelete(List<Long> ids);

    /**
     * 根据ID查询RSS订阅
     * @param id
     * @return
     */
    RssSubscriptions getById(Long id);

    /**
     * 获取所有激活的订阅
     * @return
     */
    List<RssSubscriptions> getAllActiveSubscriptions();

    /**
     * 根据邮箱取消订阅
     * @param email
     */
    void unsubscribeByEmail(String email);

    /**
     * 根据访客ID取消订阅（访客端使用，需token验证）
     * @param visitorId
     */
    void unsubscribeByVisitorId(Long visitorId);

    /**
     * 检查访客是否已订阅
     * @param visitorId
     * @return
     */
    boolean hasSubscribed(Long visitorId);

    /**
     * 获取访客订阅详情
     * @param visitorId
     * @return
     */
    RssSubscriptionStatusVO getSubscriptionStatus(Long visitorId);
}
