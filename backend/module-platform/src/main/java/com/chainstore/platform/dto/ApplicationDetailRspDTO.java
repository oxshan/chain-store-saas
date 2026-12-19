package com.chainstore.platform.dto;

import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.enums.ApplicationStatus;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 入驻申请详情响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicationDetailRspDTO {

    private Long id;
    private String companyName;
    private String licenseNo;
    /** 营业执照的临时查看地址（15 分钟有效）；没有上传或文件服务未配置时为 null。 */
    private String licenseFileUrl;
    private String shopName;
    private BusinessMode businessMode;
    private String contactName;
    private String contactPhone;
    private ApplicationStatus status;
    private String rejectReason;
    private LocalDateTime submittedAt;
    private Long reviewedBy;
    /** 审核人姓名。 */
    private String reviewedByName;
    private LocalDateTime reviewedAt;
    private Long merchantId;
    /** 审核通过后生成的店铺编码。 */
    private String shopCode;
}
