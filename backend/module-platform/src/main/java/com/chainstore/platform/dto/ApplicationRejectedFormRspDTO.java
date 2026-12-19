package com.chainstore.platform.dto;

import com.chainstore.platform.api.BusinessMode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 被驳回的申请上次填写的内容。营业执照不带出：对象 key 不外传，重新提交时需要重新上传。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApplicationRejectedFormRspDTO {

    private String companyName;
    private String licenseNo;
    private String contactName;
    private String contactPhone;
    private String shopName;
    private BusinessMode businessMode;
}
