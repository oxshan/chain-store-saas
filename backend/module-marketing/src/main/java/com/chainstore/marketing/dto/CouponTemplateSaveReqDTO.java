package com.chainstore.marketing.dto;

import com.chainstore.marketing.enums.CouponType;
import com.chainstore.marketing.enums.ScopeType;
import com.chainstore.marketing.enums.ValidType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Data;

@Data
@Schema(description = "新建 / 编辑优惠券模板请求")
public class CouponTemplateSaveReqDTO {

    @NotBlank(message = "优惠券名称不能为空")
    @Size(max = 64, message = "优惠券名称不能超过 64 个字符")
    @Schema(description = "优惠券名称")
    private String name;

    @NotNull(message = "优惠券类型不能为空")
    @Schema(description = "AMOUNT_OFF / DISCOUNT")
    private CouponType type;

    @NotNull(message = "使用门槛不能为空")
    @Min(value = 0, message = "使用门槛不能为负数")
    @Schema(description = "使用门槛，单位分，0 表示无门槛")
    private Long thresholdAmount;

    @Schema(description = "满减券面额，单位分（AMOUNT_OFF 必填且 > 0）")
    private Long discountAmount;

    @Schema(description = "折扣券折扣率，1-99（85 = 8.5 折，DISCOUNT 必填）")
    private Integer discountRate;

    @Schema(description = "折扣券封顶金额，单位分（可选，填时须 > 0）")
    private Long maxDiscountAmount;

    @NotNull(message = "适用门店范围不能为空")
    @Schema(description = "ALL / SPECIFIED")
    private ScopeType storeScope;

    @Schema(description = "指定门店 ID 列表（storeScope=SPECIFIED 时必填）")
    private List<Long> storeIds;

    @NotNull(message = "适用商品范围不能为空")
    @Schema(description = "ALL / SPECIFIED")
    private ScopeType productScope;

    @Schema(description = "指定总部商品 ID 列表（productScope=SPECIFIED 时必填）")
    private List<Long> productIds;

    @NotNull(message = "有效期类型不能为空")
    @Schema(description = "FIXED / RELATIVE")
    private ValidType validType;

    @Schema(description = "固定有效期开始时间（FIXED 必填）")
    private LocalDateTime validStart;

    @Schema(description = "固定有效期结束时间（FIXED 必填，须晚于 validStart）")
    private LocalDateTime validEnd;

    @Schema(description = "领取后有效天数（RELATIVE 必填且 > 0）")
    private Integer validDays;

    @NotNull(message = "发放总量不能为空")
    @Min(value = 1, message = "发放总量必须大于 0")
    @Schema(description = "发放总量")
    private Integer totalQty;

    @NotNull(message = "每人限领张数不能为空")
    @Min(value = 1, message = "每人限领张数必须大于 0")
    @Schema(description = "每人限领张数")
    private Integer perCustomerLimit;
}
