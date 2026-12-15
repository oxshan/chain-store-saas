package com.chainstore.mock.map.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 网页上的测试 POI。 */
@Data
public class PoiRspDTO {

    private Long id;
    private String name;
    private String type;
    private String typecode;
    private String adcode;
    /** 所在省市区，如 上海市静安区；区县编码不存在时为空 */
    private String district;
    private String address;
    private BigDecimal lng;
    private BigDecimal lat;
    private String tel;
    private LocalDateTime updatedAt;
}
