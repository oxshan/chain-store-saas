package com.chainstore.platform.dto;

import com.chainstore.platform.enums.ApplicationStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 入驻申请提交响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicationSubmitRspDTO {

    private Long id;
    private ApplicationStatus status;
    /** true = 在上次被驳回的申请上重新提交。 */
    private boolean resubmitted;
}
