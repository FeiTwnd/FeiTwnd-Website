package cc.feitwnd;

import cc.feitwnd.dto.ArticleDTO;
import cc.feitwnd.entity.Articles;
import cc.feitwnd.mapper.ArticleMapper;
import cc.feitwnd.service.article.impl.ArticleServiceImpl;
import cc.feitwnd.service.async.SummaryBackfillAsyncService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;


import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ArticleServiceRegressionTest {
    @Mock ArticleMapper articles;
    @Mock SummaryBackfillAsyncService summaries;

    @InjectMocks ArticleServiceImpl articleService;

    @Test
    void newDraftReturnsGeneratedIdWithoutSchedulingSummary() {
        doAnswer(invocation -> {
            invocation.getArgument(0, Articles.class).setId(42L);
            return null;
        }).when(articles).insert(any());

        var result = articleService.createArticle(ArticleDTO.builder()
                .contentMarkdown("正文").isPublished(0).aiGenerateSummary(true).build());

        assertEquals(42L, result.id());
        verifyNoInteractions(summaries);
    }
}
