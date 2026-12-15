package com.chainstore.mock.map.dto;

import java.util.List;
import lombok.Data;

/** 逆地理编码的地址元素。没有值的字段是空数组 {@code []}。 */
@Data
public class AddressComponentRspDTO {

    private Object country;
    private Object province;
    /** 直辖市、省直辖县时为空 */
    private Object city;
    private Object citycode;
    private Object district;
    private Object adcode;
    private Object township;
    private Object towncode;
    private NameTypeRspDTO neighborhood;
    private NameTypeRspDTO building;
    private StreetNumberRspDTO streetNumber;
    private List<Object> businessAreas;
}
