package com.chainstore.platform.convert;

import com.chainstore.platform.dto.ApplicationDetailRspDTO;
import com.chainstore.platform.dto.ApplicationListItemRspDTO;
import com.chainstore.platform.dto.ApplicationProgressRspDTO;
import com.chainstore.platform.dto.ApplicationRejectedFormRspDTO;
import com.chainstore.platform.dto.ApplicationSubmitReqDTO;
import com.chainstore.platform.enums.ApplicationStatus;
import com.chainstore.platform.model.Merchant;
import com.chainstore.platform.model.MerchantApplication;
import com.chainstore.platform.model.Plan;
import com.chainstore.platform.model.PlatAdmin;

/** 入驻申请实体与 DTO 转换。 */
public final class ApplicationConvert {

    private ApplicationConvert() {
    }

    public static MerchantApplication toNewEntity(ApplicationSubmitReqDTO request, String licenseFileKey) {
        MerchantApplication application = new MerchantApplication();
        application.setCompanyName(request.getCompanyName().trim());
        application.setLicenseNo(request.getLicenseNo());
        application.setLicenseFileKey(licenseFileKey);
        application.setContactName(request.getContactName().trim());
        application.setContactPhone(request.getContactPhone());
        application.setShopName(request.getShopName().trim());
        application.setBusinessMode(request.getBusinessMode());
        application.setStatus(ApplicationStatus.PENDING);
        return application;
    }

    public static ApplicationListItemRspDTO toListItemRsp(MerchantApplication application) {
        return ApplicationListItemRspDTO.builder()
                .id(application.getId())
                .companyName(application.getCompanyName())
                .licenseNo(application.getLicenseNo())
                .shopName(application.getShopName())
                .businessMode(application.getBusinessMode())
                .contactName(application.getContactName())
                .contactPhone(application.getContactPhone())
                .status(application.getStatus())
                .submittedAt(application.getCreatedAt())
                .reviewedAt(application.getReviewedAt())
                .build();
    }

    public static ApplicationDetailRspDTO toDetailRsp(
            MerchantApplication application,
            String licenseFileUrl,
            PlatAdmin reviewer,
            Merchant merchant) {
        return ApplicationDetailRspDTO.builder()
                .id(application.getId())
                .companyName(application.getCompanyName())
                .licenseNo(application.getLicenseNo())
                .licenseFileUrl(licenseFileUrl)
                .shopName(application.getShopName())
                .businessMode(application.getBusinessMode())
                .contactName(application.getContactName())
                .contactPhone(application.getContactPhone())
                .status(application.getStatus())
                .rejectReason(application.getRejectReason())
                .submittedAt(application.getCreatedAt())
                .reviewedBy(application.getReviewedBy())
                .reviewedByName(reviewer == null ? null : reviewer.getName())
                .reviewedAt(application.getReviewedAt())
                .merchantId(application.getMerchantId())
                .shopCode(merchant == null ? null : merchant.getShopCode())
                .build();
    }

    public static ApplicationRejectedFormRspDTO toRejectedFormRsp(MerchantApplication application) {
        return ApplicationRejectedFormRspDTO.builder()
                .companyName(application.getCompanyName())
                .licenseNo(application.getLicenseNo())
                .contactName(application.getContactName())
                .contactPhone(application.getContactPhone())
                .shopName(application.getShopName())
                .businessMode(application.getBusinessMode())
                .build();
    }

    public static ApplicationProgressRspDTO toProgressRsp(
            MerchantApplication application,
            Merchant merchant,
            Plan plan) {
        ApplicationRejectedFormRspDTO rejectedForm = application.getStatus() == ApplicationStatus.REJECTED
                ? toRejectedFormRsp(application)
                : null;
        return ApplicationProgressRspDTO.builder()
                .status(application.getStatus())
                .shopName(application.getShopName())
                .businessMode(application.getBusinessMode())
                .rejectReason(application.getRejectReason())
                .submittedAt(application.getCreatedAt())
                .reviewedAt(application.getReviewedAt())
                .shopCode(merchant == null ? null : merchant.getShopCode())
                .planName(plan == null ? null : plan.getName())
                .planExpireAt(merchant == null ? null : merchant.getPlanExpireAt())
                .rejectedForm(rejectedForm)
                .build();
    }
}
