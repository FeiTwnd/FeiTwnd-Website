package cc.feitwnd.dto;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.IOException;
import java.io.Serializable;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;

/**
 * 经历DTO
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExperienceDTO implements Serializable {

    private Long id;

    // 类型，0-教育经历，1-实习及工作经历,2-项目经历
    @NotNull(message = "经历类型不能为空")
    private Integer type;

    // 标题,公司名/学校名/项目名
    @NotBlank(message = "标题不能为空")
    @Size(max = 50, message = "标题不能超过50字")
    private String title;

    // 副标题,职位/专业/项目角色
    @Size(max = 100, message = "副标题不能超过100字")
    private String subtitle;

    // logo
    private String logoUrl;

    // 内容
    @NotBlank(message = "内容不能为空")
    private String content;

    // 开始时间
    @NotNull(message = "开始时间不能为空")
    @JsonDeserialize(using = ExperienceDateDeserializer.class)
    private LocalDate startDate;

    // 结束时间
    @JsonDeserialize(using = ExperienceDateDeserializer.class)
    private LocalDate endDate;

    // 是否可见
    private Integer isVisible;

    /** 管理端可只填年月，完整日期保留原日，结束日期留空表示至今。 */
    public static class ExperienceDateDeserializer extends JsonDeserializer<LocalDate> {
        @Override
        public LocalDate deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            String value = parser.getText().trim();
            if (value.isEmpty()) {
                return null;
            }
            try {
                return value.length() == 7 ? YearMonth.parse(value).atDay(1) : LocalDate.parse(value);
            } catch (DateTimeParseException e) {
                throw context.weirdStringException(value, LocalDate.class, "经历日期格式应为 yyyy-MM 或 yyyy-MM-dd");
            }
        }
    }
}
