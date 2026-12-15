package com.chainstore.mall.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端门店摘要（用于店铺摘要与首页当前门店条）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallStoreBriefRspDTO {

    private Long id;
    private String name;
    private String code;
    private Boolean pickupEnabled;
    private String address;
    private BigDecimal lat;
    private BigDecimal lng;

    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    private Long distanceMeters;
}
