package com.chainstore.mock.map.dto;

import lombok.Data;

/** {@code GET /v3/assistant/inputtips} 的参数。 */
@Data
public class InputTipsReqDTO {

    /** 查询关键词，必填 */
    private String keywords;
    /** POI 分类码，多个用 | 分隔 */
    private String type;
    /** "经度,纬度"：在这个位置附近优先返回 */
    private String location;
    /** 搜索城市：adcode、中文名或全拼 */
    private String city;
    /** true = 仅返回指定城市的数据 */
    private String citylimit;
    /** all（默认）/ poi / bus / busline，多个用 | 分隔；模拟服务只有 POI 数据 */
    private String datatype;
}
