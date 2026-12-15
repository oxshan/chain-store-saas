package com.chainstore.store.dto;

import com.chainstore.store.api.dto.BranchStatus;
import com.chainstore.store.api.dto.BusinessHours;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import com.chainstore.store.api.dto.ProductSyncMode;
import com.chainstore.store.api.dto.RelationType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户后台库存点详情 / 列表项出参。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LocationRspDTO {

    @Schema(description = "库存点 ID")
    private Long id;

    @Schema(description = "类型：STORE / WAREHOUSE")
    private LocationType type;

    @Schema(description = "是否共享库存模式总部仓")
    private Boolean hqWarehouse;

    @Schema(description = "名称")
    private String name;

    @Schema(description = "编码")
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
    private LocationStatus status;
    private RelationType relationType;
    private ProductSyncMode productSyncMode;
    private BranchStatus branchStatus;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
