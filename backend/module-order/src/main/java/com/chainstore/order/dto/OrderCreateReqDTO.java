package com.chainstore.order.dto;

import com.chainstore.order.convert.CartQuantityDeserializer;
import com.chainstore.order.convert.OrderAmountDeserializer;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import lombok.Data;
import lombok.EqualsAndHashCode;
import tools.jackson.databind.annotation.JsonDeserialize;

@Data
@EqualsAndHashCode(callSuper = true)
public class OrderCreateReqDTO extends CartStoreReqDTO {

    @NotNull(message = "请选择履约方式")
    private OrderFulfillmentType fulfillmentType;

    @ArraySchema(schema = @Schema(type = "string"), arraySchema = @Schema(description = "本人已勾选的购物车项，与 items 二选一"))
    @Size(min = 1, message = "请选择购物车商品")
    private List<@NotNull(message = "购物车项不能为空") @Positive(message = "购物车项 ID 必须为正数") Long> cartItemIds;

    @Schema(description = "立即购买商品行，与 cartItemIds 二选一")
    @Size(min = 1, message = "请选择商品")
    private List<@Valid @NotNull(message = "商品行不能为空") OrderPreviewItemReqDTO> items;

    @Schema(type = "string", description = "本人用户券 ID，省略时不用券")
    @Positive(message = "用户券 ID 必须为正数")
    private Long memberCouponId;

    @Schema(description = "希望抵扣的积分数，省略或 0 不使用，2147483647 表示尽量使用")
    @PositiveOrZero(message = "抵扣积分不能为负数")
    @JsonDeserialize(using = CartQuantityDeserializer.class)
    private Integer requestedPoints;

    @Schema(type = "string", description = "仅快递必填，本人收货地址 ID")
    @Positive(message = "收货地址 ID 必须为正数")
    private Long addressId;

    @Schema(description = "仅自提必填，取货日期")
    private LocalDate pickupDate;

    @Schema(description = "仅自提必填，时段开始时间")
    private LocalTime pickupSlotStart;

    @Schema(description = "仅自提必填，时段结束时间")
    private LocalTime pickupSlotEnd;

    @Size(max = 255, message = "买家留言最多 255 个字")
    private String buyerRemark;

    @Schema(description = "预览时的预计实付金额（分），仅供核对，实际金额由服务端计算")
    @PositiveOrZero(message = "预计实付金额不能为负数")
    @JsonDeserialize(using = OrderAmountDeserializer.class)
    private Long clientExpectedPayAmount;

    @JsonIgnore
    @AssertTrue(message = "购物车和立即购买须选择一种，购物车项不能重复")
    public boolean isSourceValid() {
        return cartItemIds == null ? items != null : items == null && new HashSet<>(cartItemIds).size() == cartItemIds.size();
    }

    @JsonIgnore
    @AssertTrue(message = "快递配送请选择收货地址，不能指定自提日期或时段")
    public boolean isExpressValid() {
        return fulfillmentType != OrderFulfillmentType.EXPRESS
                || (addressId != null && pickupDate == null && pickupSlotStart == null && pickupSlotEnd == null);
    }

    @JsonIgnore
    @AssertTrue(message = "自提请选择日期和有效时段，不能指定收货地址")
    public boolean isPickupValid() {
        return fulfillmentType != OrderFulfillmentType.PICKUP
                || (addressId == null && pickupDate != null && pickupSlotStart != null && pickupSlotEnd != null
                && pickupSlotStart.isBefore(pickupSlotEnd));
    }
}
