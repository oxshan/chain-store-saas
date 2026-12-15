package com.chainstore.mock.map.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 一条地理编码结果。和高德一样：有值时是字符串，没有值时是空数组 {@code []}，所以部分字段声明为 Object。
 */
@Data
public class GeocodeItemRspDTO {

    @JsonProperty("formatted_address")
    private String formattedAddress;
    private String country;
    private String province;
    /** 城市电话区号；模拟服务没有这项数据，返回 [] */
    private Object citycode;
    /** 城市名；直辖市为直辖市名 */
    private Object city;
    private Object district;
    private Object township;
    private NameTypeRspDTO neighborhood;
    private NameTypeRspDTO building;
    private String adcode;
    private Object street;
    private Object number;
    /** "经度,纬度" */
    private String location;
    /** 匹配级别：省 / 市 / 区县 / 兴趣点 / 门牌号 … */
    private String level;
}
