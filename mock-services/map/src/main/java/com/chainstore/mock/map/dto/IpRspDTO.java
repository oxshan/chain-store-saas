package com.chainstore.mock.map.dto;

import lombok.Data;

/** IP 定位响应。局域网 IP 的 province 为"局域网"，非法 IP、国外 IP 各字段为空数组。 */
@Data
public class IpRspDTO {

    private String status;
    private String info;
    private String infocode;
    private Object province;
    private Object city;
    private Object adcode;
    /** 城市矩形范围 "左下经度,左下纬度;右上经度,右上纬度" */
    private Object rectangle;
}
