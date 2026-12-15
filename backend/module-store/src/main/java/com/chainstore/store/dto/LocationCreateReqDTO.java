package com.chainstore.store.dto;

import com.chainstore.store.api.dto.LocationType;
import com.chainstore.store.api.dto.ProductSyncMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import lombok.Data;

/** 新增门店 / 仓库入参。 */
@Data
public class LocationCreateReqDTO {

    @Schema(description = "类型：STORE / WAREHOUSE")
    @NotNull(message = "库存点类型不能为空")
    private LocationType type;

    @Schema(description = "名称")
    @NotBlank(message = "名称不能为空")
    @Size(max = 64, message = "名称最多 64 个字符")
    private String name;

    @Schema(description = "编码，商户内唯一（字母、数字、横线或下划线）")
    @NotBlank(message = "编码不能为空")
    @Size(max = 32, message = "编码最多 32 个字符")
    @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "编码只能包含字母、数字、短横线和下划线")
    private String code;

    @Schema(description = "省编码（6 位）")
    @Size(max = 12, message = "省编码最多 12 个字符")
    private String provinceCode;

    @Schema(description = "市编码")
    @Size(max = 12, message = "市编码最多 12 个字符")
    private String cityCode;

    @Schema(description = "区县编码（不设区的市为空）")
    @Size(max = 12, message = "区县编码最多 12 个字符")
    private String districtCode;

    @Schema(description = "详细地址")
    @Size(max = 255, message = "详细地址最多 255 个字符")
    private String address;

    @Schema(description = "纬度")
    @DecimalMin(value = "-90.0", message = "纬度范围为 -90 到 90")
    @DecimalMax(value = "90.0", message = "纬度范围为 -90 到 90")
    private BigDecimal lat;

    @Schema(description = "经度")
    @DecimalMin(value = "-180.0", message = "经度范围为 -180 到 180")
    @DecimalMax(value = "180.0", message = "经度范围为 -180 到 180")
    private BigDecimal lng;

    @Schema(description = "联系电话")
    @Size(max = 20, message = "联系电话最多 20 个字符")
    private String phone;

    @Schema(description = "营业时间列表")
    @Valid
    private List<BusinessHoursReqDTO> businessHours;

    @Schema(description = "是否支持到店自提（仓库固定 false）")
    private Boolean pickupEnabled;

    @Schema(description = "商品同步方式：AUTO / MANUAL，默认 AUTO")
    private ProductSyncMode productSyncMode;
}
