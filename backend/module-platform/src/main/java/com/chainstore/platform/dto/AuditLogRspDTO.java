package com.chainstore.platform.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 平台操作记录响应。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditLogRspDTO {

    private Long id;
    private String actorType;
    private Long actorId;
    private String actorName;
    /** 动作：APPLICATION_APPROVE、APPLICATION_REJECT、APPLICATION_RESUBMIT、MERCHANT_SUSPEND、MERCHANT_RESUME、MERCHANT_CHANGE_PLAN。 */
    private String action;
    /** 变更详情（JSON 文本）。 */
    private String detail;
    private LocalDateTime createdAt;
}
