package com.chainstore.platform.dto;

import com.chainstore.platform.api.InventoryMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 店铺设置更新请求。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantSettingUpdateReqDTO {

    @Schema(description = "是否开启快递发货")
    @NotNull(message = "不能为空")
    private Boolean expressEnabled;

    @Schema(description = "是否开启到店自提")
    @NotNull(message = "不能为空")
    private Boolean pickupEnabled;

    @Schema(description = "库存模式：只能设置一次，设置后锁定；不传表示暂不设置")
    private InventoryMode inventoryMode;

    @Schema(description = "未支付自动取消（分钟）")
    @NotNull(message = "不能为空")
    @Min(value = 1, message = "至少为 1")
    @Max(value = 1440, message = "不能超过 1440")
    private Integer unpaidCancelMinutes;

    @Schema(description = "发货后自动确认收货（天）")
    @NotNull(message = "不能为空")
    @Min(value = 1, message = "至少为 1")
    @Max(value = 30, message = "不能超过 30")
    private Integer autoConfirmDays;

    @Schema(description = "每实付 1 元得多少积分")
    @NotNull(message = "不能为空")
    @Min(value = 0, message = "不能小于 0")
    @Max(value = 1000, message = "不能超过 1000")
    private Integer pointsEarnPerYuan;

    @Schema(description = "多少积分抵 1 元")
    @NotNull(message = "不能为空")
    @Min(value = 1, message = "至少为 1")
    @Max(value = 100000, message = "不能超过 100000")
    private Integer pointsPerYuan;

    @Schema(description = "积分最多抵实付的百分比")
    @NotNull(message = "不能为空")
    @Min(value = 0, message = "不能小于 0")
    @Max(value = 100, message = "不能超过 100")
    private Integer pointsMaxDeductRatio;

    @Schema(description = "确认收货 / 核销后可申请售后的天数")
    @NotNull(message = "不能为空")
    @Min(value = 0, message = "不能小于 0")
    @Max(value = 30, message = "不能超过 30")
    private Integer afterSaleDays;

    @Schema(description = "超过取货日期多少天后标记超期未取")
    @NotNull(message = "不能为空")
    @Min(value = 0, message = "不能小于 0")
    @Max(value = 30, message = "不能超过 30")
    private Integer pickupOverdueDays;

    @Schema(description = "全部包裹签收后多少天自动确认收货")
    @NotNull(message = "不能为空")
    @Min(value = 1, message = "至少为 1")
    @Max(value = 30, message = "不能超过 30")
    private Integer signedAutoConfirmDays;
}
