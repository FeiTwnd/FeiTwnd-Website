package cc.feitwnd;

import cc.feitwnd.dto.ArticleDTO;
import cc.feitwnd.entity.ArticleComments;
import cc.feitwnd.entity.Articles;
import cc.feitwnd.mapper.ArticleCommentMapper;
import cc.feitwnd.mapper.ArticleLikeMapper;
import cc.feitwnd.mapper.ArticleMapper;
import cc.feitwnd.mapper.ArticleTagMapper;
import cc.feitwnd.service.article.impl.ArticleCommentServiceImpl;
import cc.feitwnd.service.article.impl.ArticleServiceImpl;
import cc.feitwnd.service.article.impl.ArticleTagServiceImpl;
import cc.feitwnd.service.async.SummaryBackfillAsyncService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ArticleServiceRegressionTest {
    @Mock ArticleMapper articles;
    @Mock ArticleCommentMapper comments;
    @Mock ArticleLikeMapper likes;
    @Mock ArticleTagMapper tags;
    @Mock SummaryBackfillAsyncService summaries;

    @InjectMocks ArticleServiceImpl articleService;
    @InjectMocks ArticleCommentServiceImpl commentService;
    @InjectMocks ArticleTagServiceImpl tagService;

    @Test
    void newDraftReturnsGeneratedIdWithoutSchedulingSummary() {
        doAnswer(invocation -> {
            invocation.getArgument(0, Articles.class).setId(42L);
            return null;
        }).when(articles).insert(any());

        var result = articleService.createArticle(ArticleDTO.builder()
                .contentMarkdown("正文").isPublished(0).aiGenerateSummary(true).build());

        assertEquals(42L, result.id());
        assertFalse(result.summaryQueued());
        verifyNoInteractions(summaries);
    }

    @Test
    void republicationWithEmptyAiPayloadKeepsExistingSummary() {
        when(articles.getById(1L)).thenReturn(Articles.builder()
                .id(1L).publishTime(LocalDateTime.now()).summary("原摘要").build());
        var result = articleService.updateArticle(ArticleDTO.builder()
                .id(1L).isPublished(1).summary("").aiGenerateSummary(true).build());

        verify(articles).update(argThat(article -> "原摘要".equals(article.getSummary())));
        verifyNoInteractions(summaries);
        assertFalse(result.summaryQueued());
    }

    @Test
    void republicationWithNoSummaryReportsActualQueueResult() {
        when(articles.getById(1L)).thenReturn(Articles.builder()
                .id(1L).publishTime(LocalDateTime.now()).build());
        when(summaries.queueSummary(1L, "标题", "正文")).thenReturn(false, true);
        var request = ArticleDTO.builder().id(1L).title("标题").contentMarkdown("正文")
                .isPublished(1).summary("").aiGenerateSummary(true).build();

        assertFalse(articleService.updateArticle(request).summaryQueued());
        assertTrue(articleService.updateArticle(request).summaryQueued());
    }

    @Test
    void replySelectedBeforeRootIsCountedOnlyOnce() {
        var ids = List.of(2L, 1L);
        when(comments.getByIds(ids)).thenReturn(List.of(
                ArticleComments.builder().id(2L).rootId(1L).articleId(3L).isApproved(1).build(),
                ArticleComments.builder().id(1L).articleId(3L).isApproved(1).build()));
        when(comments.countApprovedByRootId(1L)).thenReturn(1);

        commentService.batchDelete(ids);

        verify(comments).subtractCommentCount(3L, 2);
        verify(comments).deleteByRootId(1L);
    }

    @Test
    void articleAndTagDeletesRemoveDependentRows() {
        var articleIds = List.of(1L, 2L);
        articleService.batchDelete(articleIds);
        verify(comments).batchDeleteByArticleIds(articleIds);
        verify(likes).batchDeleteByArticleIds(articleIds);
        verify(tags).batchDeleteRelationsByArticleIds(articleIds);
        verify(articles).batchDelete(articleIds);

        var tagIds = List.of(3L);
        tagService.batchDelete(tagIds);
        verify(tags).batchDeleteRelationsByTagIds(tagIds);
        verify(tags).batchDelete(tagIds);
    }
}
