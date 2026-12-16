package com.chainstore.order.dto;

import com.chainstore.order.api.dto.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderCreateRspDTO {

    @Schema(type = "string", description = "支付单 ID")
    private Long payOrderId;
    private String payOrderNo;

    @Schema(type = "string", description = "店铺单 ID")
    private Long shopOrderId;
    private String shopOrderNo;

    @Schema(description = "服务端计算的实付金额（分），含运费")
    private Long payAmount;

    @Schema(allowableValues = {"CREATED", "PAID"}, description = "待支付为 CREATED，零元单直接为 PAID")
    private OrderStatus status;

    @Schema(description = "待支付自动取消时刻，零元单无需等待支付")
    private LocalDateTime expiredAt;
}
