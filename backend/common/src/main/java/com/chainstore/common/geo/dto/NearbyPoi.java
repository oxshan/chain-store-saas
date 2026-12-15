package com.chainstore.common.geo.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 逆地理编码返回的附近 POI。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NearbyPoi {

    /** 地图服务的 POI ID */
    private String id;
    private String name;
    /** 类型，如 购物服务;商场;购物中心 */
    private String type;
    private String address;
    private GeoPoint location;
    /** 到查询坐标的距离（米） */
    private Integer distanceMeters;
}
