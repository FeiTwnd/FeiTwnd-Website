package cc.feitwnd.service.async.impl;

import cc.feitwnd.extension.ai.AiSummaryGenerator;
import cc.feitwnd.mapper.ArticleMapper;
import cc.feitwnd.service.async.SummaryBackfillAsyncService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * AI 摘要异步回填服务实现
 *
 * 通过 ObjectProvider 获取 AI 生成器：AI 模块未打包（classpath 无实现类）时
 * getIfAvailable 返回 null，直接跳过，保证可插拔构建下主程序照常运行。
 */
@Slf4j
@Service
public class SummaryBackfillAsyncServiceImpl implements SummaryBackfillAsyncService {

    /** 摘要回填后需要清理的缓存（与文章发布时的缓存清理保持一致） */
    private static final List<String> ARTICLE_CACHE_NAMES =
            List.of("articleList", "articleDetail", "articleArchive", "blogReport");

    @Autowired
    private ObjectProvider<AiSummaryGenerator> aiSummaryGeneratorProvider;

    @Autowired
    private ArticleMapper articleMapper;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    @Qualifier("taskExecutor")
    private Executor taskExecutor;

    @Override
    public boolean queueSummary(Long articleId, String title, String contentMarkdown) {
        AiSummaryGenerator generator = aiSummaryGeneratorProvider.getIfAvailable();
        if (generator == null) {
            return false;
        }
        try {
            taskExecutor.execute(() -> generateAndSave(generator, articleId, title, contentMarkdown));
            return true;
        } catch (RejectedExecutionException e) {
            log.warn("摘要生成任务提交失败: articleId={}", articleId, e);
            return false;
        }
    }

    private void generateAndSave(AiSummaryGenerator generator, Long articleId, String title, String contentMarkdown) {
        try {
            String generated = generator.generateSummary(title, contentMarkdown);
            if (generated == null || generated.isBlank()) {
                log.warn("AI 摘要生成结果为空，不回填: articleId={}", articleId);
                return;
            }
            // 防御性处理首尾空白，保证回填内容干净
            String summary = generated.trim();
            // 生成期间作者可能已经补写了摘要。
            if (articleMapper.fillEmptySummary(articleId, summary) == 0) {
                return;
            }
            evictArticleCaches();
            log.info("AI 摘要回填成功: articleId={}", articleId);
        } catch (Exception e) {
            log.error("AI 摘要回填异常: articleId={}, ex={}", articleId, e.getMessage());
        }
    }

    /**
     * 清理文章相关缓存，保证博客端立即可见新摘要
     */
    private void evictArticleCaches() {
        for (String cacheName : ARTICLE_CACHE_NAMES) {
            Cache cache = cacheManager.getCache(cacheName);
            if (cache != null) {
                cache.clear();
            }
        }
    }
}
