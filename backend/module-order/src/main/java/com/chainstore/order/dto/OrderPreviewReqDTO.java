package com.chainstore.order.dto;

import com.chainstore.order.convert.CartQuantityDeserializer;
import com.chainstore.order.enums.OrderFulfillmentType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.HashSet;
import java.util.List;
import lombok.Data;
import tools.jackson.databind.annotation.JsonDeserialize;

@Data
public class OrderPreviewReqDTO {

    @Schema(type = "string", description = "当前门店 ID，自提时也是取货门店")
    @NotNull(message = "请选择门店")
    @Positive(message = "门店 ID 必须为正数")
    private Long storeId;

    @NotNull(message = "请选择履约方式")
    private OrderFulfillmentType fulfillmentType;

    @Schema(description = "快递试算必填，收货省份的六位行政区划编码")
    @Pattern(regexp = "[0-9]{6}", message = "请填写六位省份编码")
    private String provinceCode;

    @ArraySchema(schema = @Schema(type = "string"), arraySchema = @Schema(description = "本人已勾选的购物车项，与 items 二选一"))
    @Size(min = 1, message = "请选择购物车商品")
    private List<@NotNull(message = "购物车项不能为空") @Positive(message = "购物车项 ID 必须为正数") Long> cartItemIds;

    @Schema(description = "立即购买商品行，与 cartItemIds 二选一")
    @Size(min = 1, message = "请选择商品")
    private List<@Valid @NotNull(message = "商品行不能为空") OrderPreviewItemReqDTO> items;

    @Schema(type = "string", description = "本次使用的本人用户券 ID，省略时不用券")
    @Positive(message = "用户券 ID 必须为正数")
    private Long memberCouponId;

    @Schema(description = "希望抵扣的积分数，省略或 0 不使用，2147483647 表示尽量使用")
    @PositiveOrZero(message = "抵扣积分不能为负数")
    @JsonDeserialize(using = CartQuantityDeserializer.class)
    private Integer requestedPoints;

    @JsonIgnore
    @AssertTrue(message = "购物车和立即购买须选择一种，购物车项不能重复")
    public boolean isSourceValid() {
        return cartItemIds == null ? items != null : items == null && new HashSet<>(cartItemIds).size() == cartItemIds.size();
    }

    @JsonIgnore
    @AssertTrue(message = "快递配送请选择收货省份")
    public boolean isProvincePresent() {
        return fulfillmentType != OrderFulfillmentType.EXPRESS || provinceCode != null;
    }
}
