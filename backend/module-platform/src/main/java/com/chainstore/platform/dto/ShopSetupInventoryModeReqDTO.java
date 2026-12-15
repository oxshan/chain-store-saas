package com.chainstore.platform.dto;

import com.chainstore.platform.api.InventoryMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 第 2 步：锁定库存模式入参（仅连锁商户）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShopSetupInventoryModeReqDTO {

    @Schema(description = "库存模式：SHARED 共享库存 / PER_STORE 独立库存")
    @NotNull(message = "请选择库存模式")
    private InventoryMode inventoryMode;
}
