package com.chainstore.platform.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 入驻申请审核通过响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicationApproveRspDTO {

    private Long merchantId;
    private String shopCode;
}
