package com.chainstore.order.dto;

import com.chainstore.product.api.dto.FulfillmentType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class OrderPreviewItemRspDTO {
    @Schema(description = "请求中 cartItemIds 或 items 的下标，从 0 开始")
    private Integer itemIndex;
    @Schema(type = "string", nullable = true, description = "立即购买时为 null")
    private Long cartItemId;
    @Schema(type = "string")
    private Long hqProductId;
    @Schema(type = "string")
    private Long hqSkuId;
    private String title;
    private String specText;
    @Schema(nullable = true)
    private String mainImageUrl;
    private List<CartOptionRspDTO> options;
    @Schema(description = "门店实际单价，单位分")
    private Long price;
    private Integer qty;
    private FulfillmentType fulfillmentType;
    private Integer presaleLeadMinutes;
    @Schema(nullable = true, description = "履约冲突时为 null")
    private OrderAmountsRspDTO amounts;
}
