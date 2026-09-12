package cc.feitwnd.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 文章评论VO（树形结构）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ArticleCommentVO implements Serializable {
    private static final long serialVersionUID = 1L;
    private Long id;
    private Long articleId;
    private Long rootId;
    private Long parentId;
    private String parentNickname;
    private String content;
    private String contentHtml;
    private Integer isMarkdown;
    private Long visitorId;
    private String nickname;
    /**
     * 头像地址（仅当填写的是QQ号或QQ邮箱时由服务端下发，其余邮箱一律不下发）
     */
    private String avatar;
    private String location;
    private String userAgentOs;
    private String userAgentBrowser;
    private Integer isApproved;
    private Integer isSecret;
    private Integer isAdminReply;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;
    /**
     * 子评论列表（仅根评论有值）
     */
    private List<ArticleCommentVO> children;
}
