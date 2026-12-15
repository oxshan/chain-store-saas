package com.chainstore.common.geo.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 一条输入提示。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InputTip {

    /** 地图服务的 POI ID；提示的是区划时为 null */
    private String id;
    private String name;
    /** 所属区域，如 上海市静安区 */
    private String district;
    /** 所属区县编码，可为 null */
    private String regionCode;
    /** 坐标；提示的是区划时为 null */
    private GeoPoint location;
    /** 详细地址，可为 null */
    private String address;
}
