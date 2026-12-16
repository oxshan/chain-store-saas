package com.chainstore.order.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 修改卖家备注响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SellerRemarkRspDTO {

    private Long shopOrderId;
    private String sellerRemark;
    private LocalDateTime updatedAt;
}
