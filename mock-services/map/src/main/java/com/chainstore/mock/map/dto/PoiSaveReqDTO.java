package com.chainstore.mock.map.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import lombok.Data;

/** 网页上新增 / 修改测试 POI。 */
@Data
public class PoiSaveReqDTO {

    @NotBlank(message = "名称不能为空")
    @Size(max = 64, message = "名称最多 64 个字")
    private String name;

    @NotBlank(message = "类型不能为空")
    @Size(max = 128, message = "类型最多 128 个字")
    private String type;

    @NotBlank(message = "分类码不能为空")
    @Pattern(regexp = "\\d{6}", message = "分类码是 6 位数字")
    private String typecode;

    @NotBlank(message = "区县编码不能为空")
    @Pattern(regexp = "\\d{6}", message = "区县编码是 6 位数字")
    private String adcode;

    @NotBlank(message = "地址不能为空")
    @Size(max = 255, message = "地址最多 255 个字")
    private String address;

    @NotNull(message = "经度不能为空")
    @DecimalMin(value = "-180", message = "经度超出范围")
    @DecimalMax(value = "180", message = "经度超出范围")
    private BigDecimal lng;

    @NotNull(message = "纬度不能为空")
    @DecimalMin(value = "-90", message = "纬度超出范围")
    @DecimalMax(value = "90", message = "纬度超出范围")
    private BigDecimal lat;

    @Size(max = 32, message = "电话最多 32 个字")
    private String tel;
}
