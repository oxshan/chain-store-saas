package com.chainstore.order.dto;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class AfterSaleQueryItemRspDTO {
    private Long itemOrderId;
    private String title;
    private String specText;
    private Integer quantity;
    private Long orderItemPayAmount;
    private Long refundAmount;
    private Integer refundPoints;
}
