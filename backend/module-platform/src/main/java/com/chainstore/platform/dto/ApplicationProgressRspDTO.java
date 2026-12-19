package com.chainstore.platform.dto;

import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.enums.ApplicationStatus;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 申请人查询到的审核进度响应。只有通过了短信验证码的手机号才能拿到。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicationProgressRspDTO {

    private ApplicationStatus status;
    private String shopName;
    private BusinessMode businessMode;
    private String rejectReason;
    private LocalDateTime submittedAt;
    private LocalDateTime reviewedAt;
    /** 审核通过后的店铺编码，店铺入口为 {@code /s/{shopCode}}。 */
    private String shopCode;
    /** 审核通过时分配的套餐。 */
    private String planName;
    private LocalDateTime planExpireAt;
    /** 被驳回时带出上次填写的内容，供修改后重新提交；其他状态为 null。 */
    private ApplicationRejectedFormRspDTO rejectedForm;
}
