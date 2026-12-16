package com.chainstore.order.dto;

import com.chainstore.order.api.dto.OrderStatus;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端确认收货响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallOrderConfirmReceiveRspDTO {

    private Long shopOrderId;
    private String orderNo;
    private OrderStatus status;
    private String receiveType;
    private LocalDateTime receiveTime;
    private LocalDateTime expiredAt;
}
