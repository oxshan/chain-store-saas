package com.chainstore.order.dto;

import com.chainstore.order.api.dto.OrderStatus;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 创建发货包裹响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderShipmentRspDTO {

    private Long shipmentId;
    private Long shopOrderId;
    private String shopOrderNo;
    private Integer packageSeq;
    private String companyCode;
    private String companyName;
    private String waybillNo;
    private LocalDateTime shippedAt;
    private Long shippedBy;
    private OrderStatus orderStatus;
    private String statusEx;
    private boolean allShipped;
    private List<OrderShipmentItemRspDTO> items;
}
