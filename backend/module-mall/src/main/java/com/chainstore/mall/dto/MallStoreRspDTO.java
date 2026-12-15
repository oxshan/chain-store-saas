package com.chainstore.mall.dto;

import com.chainstore.store.api.dto.BusinessHours;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端门店列表项（含距离与「在高德地图中打开」链接）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallStoreRspDTO {

    private Long id;
    private String name;
    private String code;
    private Boolean pickupEnabled;
    private Boolean expressEnabled;
    private String provinceCode;
    private String cityCode;
    private String districtCode;
    private String address;
    private BigDecimal lat;
    private BigDecimal lng;
    private String phone;

    @Builder.Default
    private List<BusinessHours> businessHours = new ArrayList<>();

    @JsonFormat(shape = JsonFormat.Shape.NUMBER)
    private Long distanceMeters;

    /** 在高德地图中打开的外链（无坐标时为 null） */
    private String amapUri;
}
