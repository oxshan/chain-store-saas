package com.chainstore.platform.dto;

import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.enums.ApplicationStatus;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 入驻申请列表项响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicationListItemRspDTO {

    private Long id;
    private String companyName;
    private String licenseNo;
    private String shopName;
    private BusinessMode businessMode;
    private String contactName;
    private String contactPhone;
    private ApplicationStatus status;
    /** 首次提交时间。 */
    private LocalDateTime submittedAt;
    private LocalDateTime reviewedAt;
}
