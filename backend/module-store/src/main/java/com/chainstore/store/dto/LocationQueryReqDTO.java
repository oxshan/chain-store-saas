package com.chainstore.store.dto;

import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/** 商户后台库存点列表筛选入参。 */
@Data
public class LocationQueryReqDTO {

    @Schema(description = "库存点类型：STORE / WAREHOUSE")
    private LocationType type;

    @Schema(description = "状态：ACTIVE / DISABLED")
    private LocationStatus status;

    @Schema(description = "按名称、编码或详细地址模糊查询")
    private String keyword;
}
