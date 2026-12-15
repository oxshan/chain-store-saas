package com.chainstore.order.dto;

import com.chainstore.order.enums.CartInvalidReason;
import com.chainstore.product.api.dto.FulfillmentType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class CartItemRspDTO {

    @Schema(type = "string")
    private Long id;
    @Schema(type = "string")
    private Long hqProductId;
    @Schema(type = "string")
    private Long hqSkuId;
    private Integer qty;
    private Boolean selected;
    private List<CartOptionRspDTO> options;
    private Integer availableStock;
    @Schema(nullable = true)
    private String title;
    @Schema(nullable = true)
    private String specText;
    @Schema(nullable = true)
    private String mainImageUrl;
    @Schema(nullable = true, description = "当前门店单价，单位分")
    private Long price;
    @Schema(nullable = true)
    private FulfillmentType fulfillmentType;
    @Schema(nullable = true, description = "有效时为 null")
    private CartInvalidReason invalidReason;
}
