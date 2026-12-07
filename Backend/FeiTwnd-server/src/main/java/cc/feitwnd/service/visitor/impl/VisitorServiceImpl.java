package cc.feitwnd.service.visitor.impl;

import cc.feitwnd.constant.StatusConstant;
import cc.feitwnd.constant.VisitorCacheConstant;
import cc.feitwnd.dto.VisitorPageQueryDTO;
import cc.feitwnd.dto.VisitorRecordDTO;
import cc.feitwnd.entity.Visitors;
import cc.feitwnd.mapper.VisitorMapper;
import cc.feitwnd.properties.VisitorProperties;
import cc.feitwnd.result.PageResult;
import cc.feitwnd.service.visitor.AsyncVisitorService;
import cc.feitwnd.service.visitor.BlockService;
import cc.feitwnd.service.visitor.FingerprintService;
import cc.feitwnd.service.visitor.VisitorService;
import cc.feitwnd.utils.IpUtil;
import cc.feitwnd.vo.VisitorRecordVO;
import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * 访客记录服务实现
 *
 * 身份识别采用业界通用的匿名方案：服务端签发随机身份key并写入第一方 Cookie（HttpOnly），
 * 前端不感知也不需要参与，浏览器自动携带；指纹不作为身份，只用于两处兜底：
 * 1. 无Cookie时在短窗口内沿用上一次分配的身份（覆盖禁用Cookie的浏览器，避免每请求建一行）；
 * 2. 认领历史数据（指纹唯一时代留下的、还没有身份key的访客行）。
 *
 * 访客表（visitors）与浏览表（views）由同一次请求写入：主线程负责访客身份，
 * 异步线程负责浏览记录，两表必须保持引用一致。
 */
@Service
@Slf4j
public class VisitorServiceImpl implements VisitorService {

    @Autowired
    private VisitorMapper visitorMapper;
    @Autowired
    private AsyncVisitorService asyncVisitorService;
    @Autowired
    private RedisTemplate redisTemplate;
    @Autowired
    private FingerprintService fingerprintService;
    @Autowired
    private BlockService blockService;
    @Autowired
    private VisitorProperties visitorProperties;

    /** 访客信息缓存时长（小时） */
    private static final long VISITOR_CACHE_HOURS = 1;
    /** 指纹兜底映射时长（分钟）：只覆盖同一会话内浏览器不带Cookie的场景，避免不同人长时间互相合并 */
    private static final long FINGERPRINT_MAP_MINUTES = 10;

    /**
     * 爬虫/自动化工具 UA 关键字。
     * 命中的请求不算真实访客：爬虫不需要生成访客身份，而且同一类爬虫的指纹相同，
     * 会把一行访客记录挤成几百个 IP，严重污染访客与浏览统计。
     */
    private static final Pattern BOT_UA_PATTERN = Pattern.compile(
            "bot|spider|crawler|slurp|bingpreview|headless|phantomjs|lighthouse|"
                    + "python|curl|wget|httpclient|okhttp|go-http|scrapy|java/",
            Pattern.CASE_INSENSITIVE);

    /**
     * 记录访客访问信息
     * @param visitorRecordDTO 访客上报信息
     * @param request 请求对象（读取身份Cookie与请求头）
     * @param response 响应对象（下发身份Cookie）
     * @return 访客标识信息
     */
    public VisitorRecordVO recordVisitorViewInfo(VisitorRecordDTO visitorRecordDTO,
                                                 HttpServletRequest request,
                                                 HttpServletResponse response) {

        // 获取IP
        String ip = IpUtil.getClientIp(request);
        String userAgent = request.getHeader("User-Agent");

        // 爬虫与内网请求（健康检查、容器内部调用）不算访客，直接跳过，
        // 避免污染访客表/浏览表以及后续的地区、访客数统计
        if (isBot(userAgent) || IpUtil.isInternalIp(ip)) {
            log.info("【访客追踪】跳过非真实访客: ip={}, userAgent={}", ip, userAgent);
            return VisitorRecordVO.builder().isNewVisitor(false).build();
        }

        // 生成/获取会话Id
        String sessionId = getOrCreateSessionId(request);

        // 生成设备指纹（仅用于兜底，不再作为访客身份）
        String fingerprint = fingerprintService.generateVisitorFingerprint(visitorRecordDTO, request);

        // 读取服务端此前签发的身份Cookie
        String visitorKey = readVisitorKeyCookie(request);

        // 封禁与频率检查（优先按身份key，无Cookie时按指纹兜底）
        blockService.checkIfBlocked(visitorKey, fingerprint);
        blockService.checkRateLimit(visitorKey, fingerprint, ip);

        // 解析访客身份：Cookie身份 -> 指纹短窗口兜底 -> 认领历史访客 -> 新建
        Visitors visitor = resolveVisitor(visitorKey, fingerprint, sessionId, userAgent, ip);

        // 访客身份创建失败（极端并发/数据库异常）时跳过本次记录，
        // 宁可少一条浏览记录，也不写入 visitorId 悬空的脏数据
        if (visitor == null) {
            log.error("【访客追踪】访客身份创建失败，跳过本次记录: fingerprint={}, ip={}", fingerprint, ip);
            return VisitorRecordVO.builder()
                    .visitorFingerprint(fingerprint)
                    .sessionId(sessionId)
                    .isNewVisitor(false)
                    .build();
        }

        // 每次访问都下发/续期身份Cookie，保证长期不回访的用户也不会掉身份
        writeVisitorKeyCookie(request, response, visitor.getVisitorKey());

        // 异步处理：IP地理位置查询 + 访客地理信息更新 + 浏览记录写入
        // 传递 visitorId 而非对象引用，避免主线程与异步线程共享可变对象导致竞态条件
        asyncVisitorService.processGeoAndRecordViewAsync(
                visitor.getId(), ip, userAgent,
                visitorRecordDTO.getPagePath(),
                visitorRecordDTO.getReferer(),
                visitorRecordDTO.getPageTitle()
        );

        // 封装VO（立即返回，不等待异步操作完成）
        return VisitorRecordVO.builder()
                .visitorFingerprint(fingerprint)
                .sessionId(sessionId)
                .visitorId(visitor.getId())
                .isNewVisitor(visitor.getTotalViews() <= 1)
                .build();
    }

    /**
     * 解析访客身份，按优先级依次尝试
     * 1. 身份Cookie：正常回访身份，优先使用；
     * 2. 指纹短窗口映射：浏览器禁用/丢失Cookie时，短时间内沿用上一次分配的身份；
     * 3. 认领历史访客：旧数据还没有身份key，首次访问时绑定；
     * 4. 新建访客并签发新身份key。
     *
     * @param visitorKey 请求携带的身份key，可能为空
     * @param fingerprint 设备指纹
     * @param sessionId 会话ID
     * @param userAgent 用户代理
     * @param ip 客户端IP
     * @return 访客记录，全部失败返回 null
     */
    private Visitors resolveVisitor(String visitorKey, String fingerprint, String sessionId,
                                    String userAgent, String ip) {
        // 1. Cookie 身份
        if (StringUtils.hasText(visitorKey)) {
            Visitors visitor = getVisitorByKey(visitorKey);
            if (visitor != null) {
                Visitors updated = touchVisitor(visitor, sessionId, ip);
                if (updated != null) {
                    return updated;
                }
            }
            log.warn("【访客追踪】身份Cookie已失效（数据库中无此访客）: key={}", visitorKey);
        }

        // 2. 无Cookie兜底：同一指纹且同一IP在短窗口内沿用上一次身份，避免禁用Cookie的浏览器每请求建一行。
        //    必须绑定IP：指纹可伪造且撞车概率高，只按指纹会把别人的身份（连同身份Cookie）交给请求方
        Object mappedKey = redisTemplate.opsForValue().get(fingerprintMapKey(fingerprint, ip));
        if (mappedKey != null) {
            Visitors visitor = getVisitorByKey(String.valueOf(mappedKey));
            if (visitor != null) {
                Visitors updated = touchVisitor(visitor, sessionId, ip);
                if (updated != null) {
                    log.info("【访客追踪】无Cookie，按指纹短窗口沿用身份: key={}, fingerprint={}", mappedKey, fingerprint);
                    return updated;
                }
            }
        }

        // 3. 认领历史访客（旧数据迁移：指纹唯一时代的行 visitor_key 为空），要求IP一致
        Visitors claimable = visitorMapper.findClaimableByFingerprint(fingerprint, ip);
        if (claimable != null) {
            String newKey = generateVisitorKey();
            if (visitorMapper.claimVisitor(claimable.getId(), newKey) > 0) {
                claimable.setVisitorKey(newKey);
                log.info("【访客追踪】认领历史访客: id={}, fingerprint={}", claimable.getId(), fingerprint);
                Visitors updated = touchVisitor(claimable, sessionId, ip);
                if (updated != null) {
                    return updated;
                }
            }
            // 认领失败（被并发请求抢先）时继续走新建，避免返回 null
        }

        // 4. 新访客：签发新的身份key
        return createVisitor(generateVisitorKey(), fingerprint, sessionId, userAgent, ip);
    }

    /**
     * 按身份key获取访客：先查缓存，未命中回查数据库并回写缓存
     * @param visitorKey 访客身份key
     * @return 访客记录，不存在返回 null
     */
    private Visitors getVisitorByKey(String visitorKey) {
        Object cached = redisTemplate.opsForValue().get(VisitorCacheConstant.VISITOR_KEY + visitorKey);
        if (cached != null) {
            return (Visitors) cached;
        }
        Visitors visitor = visitorMapper.findByVisitorKey(visitorKey);
        if (visitor != null) {
            cacheVisitor(visitor);
        }
        return visitor;
    }

    /**
     * 更新访客访问信息（会话、IP、最后访问时间、访问次数）
     * @param visitor 访客记录
     * @param sessionId 会话ID
     * @param ip 客户端IP
     * @return 更新后的访客记录；记录已被删除时返回 null
     */
    private Visitors touchVisitor(Visitors visitor, String sessionId, String ip) {
        visitor.setSessionId(sessionId);
        visitor.setIp(ip);
        visitor.setLastVisitTime(LocalDateTime.now());
        visitor.setTotalViews(nextViews(visitor.getTotalViews()));
        if (visitorMapper.updateById(visitor) == 0) {
            // 记录已被删除（数据库重建/人工清理），清掉缓存由调用方按后续策略重建
            log.warn("【访客追踪】访客记录已不存在，清除缓存: id={}, key={}",
                    visitor.getId(), visitor.getVisitorKey());
            clearVisitorCache(visitor.getVisitorKey(), visitor.getFingerprint(), visitor.getIp());
            return null;
        }
        cacheVisitor(visitor);
        return visitor;
    }

    /**
     * 创建新访客记录并签发身份key
     * @param visitorKey 新签发的访客身份key
     * @param fingerprint 设备指纹
     * @param sessionId 会话ID
     * @param userAgent 用户代理
     * @param ip 客户端IP
     * @return 新建的访客记录
     */
    private Visitors createVisitor(String visitorKey, String fingerprint, String sessionId,
                                   String userAgent, String ip) {
        log.info("【访客追踪】新访客创建: fingerprint={}, ip={}", fingerprint, ip);
        Visitors visitor = Visitors.builder()
                .fingerprint(fingerprint)
                .visitorKey(visitorKey)
                .sessionId(sessionId)
                .ip(ip)
                .userAgent(userAgent)
                .firstVisitTime(LocalDateTime.now())
                .lastVisitTime(LocalDateTime.now())
                .totalViews(1L)
                .isBlocked(StatusConstant.DISABLE)
                .build();
        try {
            visitorMapper.insertVisitor(visitor);
        } catch (DuplicateKeyException e) {
            // 见 fallbackToLatestByFingerprint 注释：兼容未执行迁移脚本的旧库
            return fallbackToLatestByFingerprint(fingerprint, sessionId, ip);
        }
        log.info("【访客追踪】新访客插入成功: id={}, key={}, fingerprint={}",
                visitor.getId(), visitorKey, fingerprint);
        cacheVisitor(visitor);
        return visitor;
    }

    /**
     * 兼容尚未执行迁移脚本的数据库：旧库 fingerprint 仍是唯一索引，
     * 同一指纹的第二个访客插入会冲突，这里退化为复用该指纹最近一次访问的记录，
     * 保证升级顺序（先发版后执行 SQL）时站点不会报错。
     *
     * @param fingerprint 设备指纹
     * @param sessionId 会话ID
     * @param ip 客户端IP
     * @return 复用后的访客记录，无可复用记录时返回 null
     */
    private Visitors fallbackToLatestByFingerprint(String fingerprint, String sessionId, String ip) {
        Visitors latest = visitorMapper.findLatestByFingerprint(fingerprint);
        // 同样要求IP一致，避免借插入冲突复用他人身份
        if (latest == null || !Objects.equals(latest.getIp(), ip)) {
            return null;
        }
        log.warn("【访客追踪】访客插入冲突，退化为复用同指纹记录，请确认已执行访客身份迁移脚本: fingerprint={}", fingerprint);
        return touchVisitor(latest, sessionId, ip);
    }

    /**
     * 写入访客缓存与指纹兜底映射
     * @param visitor 访客记录
     */
    private void cacheVisitor(Visitors visitor) {
        if (!StringUtils.hasText(visitor.getVisitorKey())) {
            return;
        }
        redisTemplate.opsForValue().set(
                VisitorCacheConstant.VISITOR_KEY + visitor.getVisitorKey(),
                visitor, VISITOR_CACHE_HOURS, TimeUnit.HOURS);
        // 指纹兜底映射：浏览器不带Cookie时也能在短窗口内沿用同一身份（按指纹+IP）
        if (StringUtils.hasText(visitor.getFingerprint()) && StringUtils.hasText(visitor.getIp())) {
            redisTemplate.opsForValue().set(
                    fingerprintMapKey(visitor.getFingerprint(), visitor.getIp()),
                    visitor.getVisitorKey(), FINGERPRINT_MAP_MINUTES, TimeUnit.MINUTES);
        }
    }

    /**
     * 指纹兜底映射的 Redis key：指纹 + IP
     * @param fingerprint 设备指纹
     * @param ip 客户端IP
     * @return Redis key
     */
    private String fingerprintMapKey(String fingerprint, String ip) {
        return VisitorCacheConstant.FINGERPRINT_KEY_MAP + fingerprint + ":" + ip;
    }

    /**
     * 清除访客相关缓存（身份缓存、指纹兜底映射、封禁缓存）
     * @param visitorKey 访客身份key，可为空
     * @param fingerprint 设备指纹，可为空
     * @param ip 访客最后一次访问的IP，可为空
     */
    private void clearVisitorCache(String visitorKey, String fingerprint, String ip) {
        if (StringUtils.hasText(visitorKey)) {
            redisTemplate.delete(VisitorCacheConstant.VISITOR_KEY + visitorKey);
            redisTemplate.delete(VisitorCacheConstant.BLOCKED_KEY + visitorKey);
        }
        if (StringUtils.hasText(fingerprint)) {
            if (StringUtils.hasText(ip)) {
                redisTemplate.delete(fingerprintMapKey(fingerprint, ip));
            }
            redisTemplate.delete(VisitorCacheConstant.BLOCKED_FP_KEY + fingerprint);
        }
    }

    /**
     * 生成访客身份key（随机、不可猜测，前端与用户都不需要理解其含义）
     * @return 32位十六进制身份key
     */
    private String generateVisitorKey() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /**
     * 从 Cookie 中读取访客身份key
     * @param request 请求对象
     * @return 身份key，不存在返回 null
     */
    private String readVisitorKeyCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        String cookieName = visitorProperties.getCookieName();
        for (Cookie cookie : cookies) {
            if (cookieName.equals(cookie.getName()) && StringUtils.hasText(cookie.getValue())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    /**
     * 下发/续期访客身份Cookie（HttpOnly，前端无需感知）
     * @param request 请求对象（用于判断是否 HTTPS）
     * @param response 响应对象
     * @param visitorKey 访客身份key
     */
    private void writeVisitorKeyCookie(HttpServletRequest request, HttpServletResponse response, String visitorKey) {
        if (!StringUtils.hasText(visitorKey)) {
            return;
        }
        ResponseCookie.ResponseCookieBuilder builder = ResponseCookie
                .from(visitorProperties.getCookieName(), visitorKey)
                .path("/")
                .maxAge(Duration.ofDays(visitorProperties.getCookieMaxAgeDays()))
                .httpOnly(true)
                .sameSite("Lax")
                .secure(isSecureRequest(request));
        if (StringUtils.hasText(visitorProperties.getCookieDomain())) {
            builder.domain(visitorProperties.getCookieDomain());
        }
        response.addHeader(HttpHeaders.SET_COOKIE, builder.build().toString());
    }

    /**
     * 判断当前请求是否为 HTTPS（兼容 Nginx/CDN 反代场景）
     * @param request 请求对象
     * @return HTTPS 返回 true
     */
    private boolean isSecureRequest(HttpServletRequest request) {
        if (request.isSecure()) {
            return true;
        }
        String forwardedProto = request.getHeader("X-Forwarded-Proto");
        return forwardedProto != null && forwardedProto.startsWith("https");
    }

    /**
     * 获取或创建会话ID
     * @param request
     * @return
     */
    private String getOrCreateSessionId(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if(session==null){
            session = request.getSession(true);
            // 设置会话属性创建时间
            session.setAttribute("visitTime", LocalDateTime.now());
        }
        return session.getId();
    }

    /**
     * 计算下一次访问次数：历史数据可能存在 total_views 为空，避免空指针
     * @param current 当前访问次数
     * @return 下一次访问次数
     */
    private long nextViews(Long current) {
        return current == null ? 1L : current + 1;
    }

    /**
     * 判断 User-Agent 是否为爬虫/自动化工具
     * @param userAgent 请求头中的 User-Agent
     * @return 命中爬虫关键字返回 true
     */
    private boolean isBot(String userAgent) {
        return userAgent != null && BOT_UA_PATTERN.matcher(userAgent).find();
    }

    /**
     * 分页查询访客列表
     * @param visitorPageQueryDTO
     * @return
     */
    public PageResult pageQuery(VisitorPageQueryDTO visitorPageQueryDTO) {
        PageHelper.startPage(visitorPageQueryDTO.getPage(), visitorPageQueryDTO.getPageSize());

        Page<Visitors> page = visitorMapper.pageQuery(visitorPageQueryDTO);

        return new PageResult(page.getTotal(), page.getResult());
    }

    /**
     * 批量封禁访客
     * @param ids
     */
    public void batchBlock(List<Long> ids) {
        visitorMapper.batchBlock(ids);
    }

    /**
     * 批量解封访客（同时清除 Redis 封禁与身份缓存）
     * @param ids
     */
    public void batchUnblock(List<Long> ids) {
        // 先查出这些访客的身份key与指纹，用于清除 Redis 缓存
        for (Long id : ids) {
            Visitors visitor = visitorMapper.findById(id);
            if (visitor != null) {
                clearVisitorCache(visitor.getVisitorKey(), visitor.getFingerprint(), visitor.getIp());
            }
        }
        visitorMapper.batchUnblock(ids);
    }
}
