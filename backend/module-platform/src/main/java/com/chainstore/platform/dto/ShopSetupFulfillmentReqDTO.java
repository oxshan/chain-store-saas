package com.chainstore.platform.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 第 3 步：履约方式配置入参。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShopSetupFulfillmentReqDTO {

    @Schema(description = "是否开启快递发货")
    @NotNull(message = "不能为空")
    private Boolean expressEnabled;

    @Schema(description = "是否开启到店自提")
    @NotNull(message = "不能为空")
    private Boolean pickupEnabled;
}
