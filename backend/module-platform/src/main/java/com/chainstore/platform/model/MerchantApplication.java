package com.chainstore.platform.model;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.BaseEntity;
import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.enums.ApplicationStatus;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 入驻申请。驳回后重新提交在原记录上改回 PENDING。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("plat_merchant_application")
public class MerchantApplication extends BaseEntity {

    private String companyName;
    private String licenseNo;
    private String licenseFileKey;
    private String contactName;
    private String contactPhone;
    private String shopName;
    private BusinessMode businessMode;
    private ApplicationStatus status;
    private String rejectReason;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    private Long merchantId;
    @TableLogic
    private Boolean deleted;
}
