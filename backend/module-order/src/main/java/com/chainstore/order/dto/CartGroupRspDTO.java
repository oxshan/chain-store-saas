package com.chainstore.order.dto;

import com.chainstore.product.api.dto.FulfillmentType;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class CartGroupRspDTO {

    private FulfillmentType fulfillmentType;
    @ArraySchema(schema = @Schema(type = "string"))
    private List<Long> itemIds;
    private Integer selectedQty;
    private Long selectedAmount;
}
