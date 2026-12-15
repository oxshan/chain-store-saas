package com.chainstore.order.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class CartRspDTO {

    @Schema(type = "string")
    private Long storeId;
    private List<CartItemRspDTO> validItems;
    private List<CartItemRspDTO> invalidItems;
    private Integer selectedQty;
    @Schema(description = "勾选的有效商品按当前门店单价合计，单位分")
    private Long selectedAmount;
    private Boolean allSelected;
    private Boolean fulfillmentConflict;
    @Schema(description = "仅勾选的有效商品同时含仅快递、仅自提时返回分组，双履约商品单列")
    private List<CartGroupRspDTO> groups;
}
