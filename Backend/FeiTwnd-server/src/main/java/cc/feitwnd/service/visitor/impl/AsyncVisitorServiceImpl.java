package cc.feitwnd.service.visitor.impl;

import cc.feitwnd.entity.Views;
import cc.feitwnd.entity.Visitors;
import cc.feitwnd.mapper.ViewMapper;
import cc.feitwnd.mapper.VisitorMapper;
import cc.feitwnd.service.visitor.AsyncVisitorService;
import cc.feitwnd.utils.IpUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 异步访客服务实现（地理位置查询和浏览记录写入异步化）
 */
@Service
@Slf4j
public class AsyncVisitorServiceImpl implements AsyncVisitorService {

    @Autowired
    private VisitorMapper visitorMapper;
    @Autowired
    private ViewMapper viewMapper;

    /**
     * 异步处理：IP地理位置查询 + 访客地理信息更新 + 浏览记录写入
     * 接收 visitorId 而非 Visitors 对象引用，避免主线程与异步线程共享可变对象导致竞态条件
     */
    @Async("taskExecutor")
    public void processGeoAndRecordViewAsync(Long visitorId, String ip, String userAgent,
                                              String pagePath, String referer, String pageTitle) {
        try {
            // 先确认访客记录存在：不存在就直接跳过，绝不写入 visitorId 悬空的浏览记录，
            // 否则会出现"浏览表有记录、访客表查不到这个人"的不同步数据
            Visitors current = visitorId == null ? null : visitorMapper.findById(visitorId);
            if (current == null) {
                log.warn("异步处理访客记录跳过：访客不存在 visitorId={}, ip={}", visitorId, ip);
                return;
            }

            // 耗时操作：IP地理位置查询
            Map<String, String> geoInfo = IpUtil.getGeoInfo(ip);

            String country = geoInfo.get("country");
            String province = geoInfo.get("province");
            String city = geoInfo.get("city");

            // 仅在地理位置有效且发生变化时更新，避免与主线程的访问计数产生竞态
            if (country != null && !country.isEmpty()) {
                boolean geoChanged = !equalsNullSafe(current.getCountry(), country)
                        || !equalsNullSafe(current.getProvince(), province)
                        || !equalsNullSafe(current.getCity(), city);

                if (geoChanged) {
                    // 仅更新地理位置字段，避免覆盖主线程刚写入的 IP、访问次数等字段
                    Visitors geoUpdate = Visitors.builder()
                            .id(visitorId)
                            .country(country)
                            .province(province)
                            .city(city)
                            .build();
                    visitorMapper.updateById(geoUpdate);
                }
            }

            // 写入浏览记录
            Views view = Views.builder()
                    .visitorId(visitorId)
                    .pagePath(pagePath)
                    .referer(referer)
                    .pageTitle(pageTitle)
                    .ipAddress(ip)
                    .userAgent(userAgent)
                    .viewTime(LocalDateTime.now())
                    .build();
            viewMapper.insert(view);

            log.debug("异步处理访客记录完成: visitorId={}, ip={}", visitorId, ip);
        } catch (Exception e) {
            log.error("异步处理访客记录失败: visitorId={}, ip={}, ex={}", visitorId, ip, e.getMessage());
        }
    }

    private boolean equalsNullSafe(String a, String b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        return a.equals(b);
    }
}
