package cc.feitwnd.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class VisitorPageQueryDTO {

    // 页码
    private int page;

    // 每页显示数量
    private int pageSize;

    // 国家
    private String country;

    // 省份
    private String province;

    // 城市
    private String city;

    // IP地址（模糊匹配，注意访客表存的是最近一次访问的IP）
    private String ip;

    // 状态,是否被封禁 0正常 1封禁
    private Integer status;
}
