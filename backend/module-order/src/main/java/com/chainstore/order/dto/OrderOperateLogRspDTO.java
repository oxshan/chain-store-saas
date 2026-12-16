package com.chainstore.order.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 订单操作日志条目。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderOperateLogRspDTO {

    private Long id;
    private String operateType;
    private String operatorType;
    private Long operatorId;
    private String fromContent;
    private String toContent;
    private String remark;
    private LocalDateTime createdAt;
}
