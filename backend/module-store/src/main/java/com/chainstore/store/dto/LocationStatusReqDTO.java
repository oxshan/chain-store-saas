package com.chainstore.store.dto;

import com.chainstore.store.api.dto.LocationStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 切换库存点状态入参。 */
@Data
public class LocationStatusReqDTO {

    @Schema(description = "目标状态：ACTIVE / DISABLED")
    @NotNull(message = "状态不能为空")
    private LocationStatus status;
}
