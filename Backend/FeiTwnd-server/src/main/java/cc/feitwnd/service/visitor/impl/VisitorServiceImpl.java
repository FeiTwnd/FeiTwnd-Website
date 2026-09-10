package cc.feitwnd.service.visitor.impl;

import cc.feitwnd.constant.StatusConstant;
import cc.feitwnd.dto.VisitorPageQueryDTO;
import cc.feitwnd.dto.VisitorRecordDTO;
import cc.feitwnd.entity.Visitors;
import cc.feitwnd.mapper.VisitorMapper;
import cc.feitwnd.result.PageResult;
import cc.feitwnd.service.visitor.AsyncVisitorService;
import cc.feitwnd.service.visitor.BlockService;
import cc.feitwnd.service.visitor.FingerprintService;
import cc.feitwnd.service.visitor.VisitorService;
import cc.feitwnd.service.visitor.VisitorTokenService;
import cc.feitwnd.utils.IpUtil;
import cc.feitwnd.vo.VisitorRecordVO;
import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * 访客记录服务实现
 *
 * 访客表（visitors）与浏览表（views）由同一次请求写入：主线程负责访客身份，
 * 异步线程负责浏览记录。两表必须保持引用一致，否则会出现"浏览记录有、访客查不到"的脏数据。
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
    private VisitorTokenService visitorTokenService;

    // Redis键前缀
    public static final String VISITOR_KEY = "visitor:fingerprint:";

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
     * @param visitorRecordDTO
     * @param request
     * @return
     */
    public VisitorRecordVO recordVisitorViewInfo(VisitorRecordDTO visitorRecordDTO, HttpServletRequest request) {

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

        // 生成设备指纹
        String fingerprint = fingerprintService.generateVisitorFingerprint(visitorRecordDTO,request);

        // 检查访客是否在缓存中有封禁记录
        blockService.checkIfBlocked(fingerprint);

        // 检查请求频率
        blockService.checkRateLimit(fingerprint,ip);

        // 查找或创建访客记录
        Visitors visitor = findOrCreateVisitor(fingerprint, sessionId, userAgent, ip);

        // 访客身份创建失败（并发删除等极端情况）时跳过本次记录，
        // 宁可少一条浏览记录，也不写入 visitorId 悬空的脏数据
        if (visitor == null) {
            log.error("【访客追踪】访客身份创建失败，跳过本次记录: fingerprint={}, ip={}", fingerprint, ip);
            return VisitorRecordVO.builder()
                    .visitorFingerprint(fingerprint)
                    .sessionId(sessionId)
                    .isNewVisitor(false)
                    .build();
        }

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
                .visitorToken(visitorTokenService.generateToken(visitor.getId(), fingerprint))
                .isNewVisitor(visitor.getTotalViews() <= 1)
                .build();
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
     * 查找或创建访客记录（不含地理位置，地理位置由异步服务填充）
     *
     * 缓存命中时若数据库更新影响 0 行，说明缓存指向的访客行已不存在（例如数据库被重建、
     * 清理过），此时必须清掉脏缓存并回退到数据库查找/重建，
     * 否则异步线程会拿着这个悬空的 visitorId 写出"访客表查不到"的浏览记录。
     *
     * @param fingerprint
     * @param sessionId
     * @param userAgent
     * @param ip
     * @return 访客记录，创建与回退均失败时返回 null
     */
    private Visitors findOrCreateVisitor(String fingerprint, String sessionId,
                                         String userAgent, String ip){
        // 尝试从Redis中获取访客信息
        String cacheKey = VISITOR_KEY + fingerprint;
        Visitors visitor = (Visitors) redisTemplate.opsForValue().get(cacheKey);

        if(visitor!=null){
            // 缓存命中,更新基本信息
            log.info("【访客追踪】缓存命中: id={}, fingerprint={}, ip={}, cachedViews={}",
                    visitor.getId(), fingerprint, ip, visitor.getTotalViews());
            visitor.setSessionId(sessionId);
            visitor.setIp(ip);
            visitor.setLastVisitTime(LocalDateTime.now());
            visitor.setTotalViews(nextViews(visitor.getTotalViews()));
            if (visitorMapper.updateById(visitor) > 0) {
                // 回写Redis缓存，保持缓存数据与数据库同步（修复totalViews等字段不一致的问题）
                redisTemplate.opsForValue().set(cacheKey, visitor, 1, TimeUnit.HOURS);
                return visitor;
            }
            // 缓存已失效：清除脏缓存，继续按指纹查库或重建
            log.warn("【访客追踪】缓存已失效（数据库中无此访客），回退处理: cachedId={}, fingerprint={}",
                    visitor.getId(), fingerprint);
            redisTemplate.delete(cacheKey);
        }

        // 通过指纹查找访客
        visitor = visitorMapper.findVisitorByFingerprint(fingerprint);

        if(visitor==null){
            // 新访客：创建记录（地理位置字段由异步任务填充）
            visitor = createVisitor(fingerprint, sessionId, userAgent, ip);
        }else{
            // 老访客：更新基本信息
            log.info("【访客追踪】老访客更新: id={}, fingerprint={}, ip={}, dbViews={}",
                    visitor.getId(), fingerprint, ip, visitor.getTotalViews());
            visitor.setLastVisitTime(LocalDateTime.now());
            visitor.setTotalViews(nextViews(visitor.getTotalViews()));
            visitor.setSessionId(sessionId);
            visitor.setIp(ip);
            if (visitorMapper.updateById(visitor) == 0) {
                // 查询与更新之间记录被删除，改为重建，避免后续写入悬空 visitorId
                log.warn("【访客追踪】更新访客失败（记录已不存在），改为重建: fingerprint={}", fingerprint);
                visitor = createVisitor(fingerprint, sessionId, userAgent, ip);
            }
        }

        // 统一写入/更新Redis缓存
        if (visitor != null) {
            redisTemplate.opsForValue().set(cacheKey, visitor, 1, TimeUnit.HOURS);
        }
        return visitor;
    }

    /**
     * 创建新访客记录
     *
     * @param fingerprint 访客指纹
     * @param sessionId 会话ID
     * @param userAgent 用户代理
     * @param ip IP地址
     * @return 新建的访客记录；并发冲突时返回已存在的记录，仍失败返回 null
     */
    private Visitors createVisitor(String fingerprint, String sessionId,
                                   String userAgent, String ip) {
        log.info("【访客追踪】新访客创建: fingerprint={}, ip={}", fingerprint, ip);
        Visitors visitor = Visitors.builder()
                .fingerprint(fingerprint)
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
            log.info("【访客追踪】新访客插入成功: id={}, fingerprint={}", visitor.getId(), fingerprint);
            return visitor;
        } catch (DuplicateKeyException e) {
            // 并发场景：另一个请求已经插入了相同指纹的访客，回退到数据库查询
            log.warn("【访客追踪】并发创建，回退查询: fingerprint={}", fingerprint);
            Visitors existing = visitorMapper.findVisitorByFingerprint(fingerprint);
            if (existing != null) {
                existing.setLastVisitTime(LocalDateTime.now());
                existing.setTotalViews(nextViews(existing.getTotalViews()));
                existing.setSessionId(sessionId);
                existing.setIp(ip);
                visitorMapper.updateById(existing);
            }
            return existing;
        }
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
     * 批量解封访客（同时清除 Redis 封禁缓存）
     * @param ids
     */
    public void batchUnblock(List<Long> ids) {
        // 先查出这些访客的 fingerprint，用于清除 Redis 封禁缓存
        for (Long id : ids) {
            Visitors visitor = visitorMapper.findById(id);
            if (visitor != null && visitor.getFingerprint() != null) {
                String blockedKey = "visitor:blocked:" + visitor.getFingerprint();
                redisTemplate.delete(blockedKey);
                // 同时清除访客信息缓存，避免旧的 isBlocked=1 状态残留
                String visitorKey = VISITOR_KEY + visitor.getFingerprint();
                redisTemplate.delete(visitorKey);
            }
        }
        visitorMapper.batchUnblock(ids);
    }
}
