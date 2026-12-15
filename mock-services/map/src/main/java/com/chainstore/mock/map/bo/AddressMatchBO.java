package com.chainstore.mock.map.bo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 从地址开头识别出的行政区划。{@code path} 为 null 表示一级都没识别出来。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AddressMatchBO {

    private RegionPathBO path;
    /** 去掉已识别的省市区后剩下的部分（如 南京西路1618号） */
    private String rest;
}
