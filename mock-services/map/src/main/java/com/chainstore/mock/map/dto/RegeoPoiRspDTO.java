package com.chainstore.mock.map.dto;

import lombok.Data;

/** 逆地理编码 extensions=all 时返回的附近 POI。 */
@Data
public class RegeoPoiRspDTO {

    private String id;
    private String name;
    private String type;
    private Object tel;
    /** 相对输入点的方位，如 东北 */
    private String direction;
    /** 到输入点的距离（米） */
    private String distance;
    private String location;
    private String address;
    private Object businessarea;
}
