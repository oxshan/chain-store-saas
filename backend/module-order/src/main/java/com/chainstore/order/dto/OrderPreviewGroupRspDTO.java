package com.chainstore.order.dto;

import com.chainstore.product.api.dto.FulfillmentType;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class OrderPreviewGroupRspDTO {
    private FulfillmentType fulfillmentType;
    @Schema(description = "原请求零基行下标，选组后仅提交这些行重新试算")
    private List<Integer> itemIndexes;
    @ArraySchema(schema = @Schema(type = "string"), arraySchema = @Schema(description = "本组购物车项 ID，立即购买时为空数组"))
    private List<Long> itemIds;
    private Integer selectedQty;
    private Long selectedAmount;
}
