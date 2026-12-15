package com.chainstore.mock.map.dto;

import lombok.Data;

/** {@code GET /v3/geocode/regeo} 的参数。 */
@Data
public class RegeoReqDTO {

    /** "经度,纬度"，必填 */
    private String location;
    /** base（默认）/ all */
    private String extensions;
    /** 附近 POI 的搜索半径，0~3000 米，默认 1000 */
    private String radius;
    /** 附近 POI 的分类码，多个用 | 分隔 */
    private String poitype;
}
