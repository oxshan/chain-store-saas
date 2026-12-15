package com.chainstore.store.dto;

import com.chainstore.store.api.dto.BusinessHours;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端可选自提门店出参。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallLocationRspDTO {

    private Long id;
    private String name;
    private String code;
    private String provinceCode;
    private String provinceName;
    private String cityCode;
    private String cityName;
    private String districtCode;
    private String districtName;
    private String address;
    private BigDecimal lat;
    private BigDecimal lng;
    private String phone;

    @Builder.Default
    private List<BusinessHours> businessHours = new ArrayList<>();

    private Boolean pickupEnabled;

    @Schema(description = "距离用户当前位置的米数；未传坐标或门店无坐标时为 null")
    private Integer distanceMeters;
}
