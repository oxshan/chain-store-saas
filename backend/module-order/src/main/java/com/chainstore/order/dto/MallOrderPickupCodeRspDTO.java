package com.chainstore.order.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端自提订单详情中的 12 位核销码与二维码载荷。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallOrderPickupCodeRspDTO {

    private String code;
    private String qrPayload;
    private String status;
    private LocalDateTime verifiedAt;
}
