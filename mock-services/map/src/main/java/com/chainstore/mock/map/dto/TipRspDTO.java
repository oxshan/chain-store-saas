package com.chainstore.mock.map.dto;

import lombok.Data;

/** 一条输入提示。区划类提示没有 id、location、address（空数组）。 */
@Data
public class TipRspDTO {

    private Object id;
    private String name;
    /** 所属区域：省+市+区（直辖市为 市+区） */
    private String district;
    private String adcode;
    private Object location;
    private Object address;
    private String typecode;
    private Object city;
}
