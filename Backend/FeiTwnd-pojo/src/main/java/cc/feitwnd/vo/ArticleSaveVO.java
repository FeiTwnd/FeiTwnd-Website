package cc.feitwnd.vo;

/** 保存后的文章 ID 及本次发布是否已提交摘要生成任务。 */
public record ArticleSaveVO(Long id, boolean summaryQueued) {
}
