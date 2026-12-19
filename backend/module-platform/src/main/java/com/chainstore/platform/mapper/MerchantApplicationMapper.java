package com.chainstore.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.enums.ApplicationStatus;
import com.chainstore.platform.model.MerchantApplication;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 入驻申请 Mapper（{@code plat_merchant_application} 为平台级表）。 */
@Mapper
public interface MerchantApplicationMapper extends BaseMapper<MerchantApplication> {

    MerchantApplication selectLatestByPhone(@Param("contactPhone") String contactPhone);

    IPage<MerchantApplication> selectApplicationPage(
            Page<MerchantApplication> page,
            @Param("status") ApplicationStatus status,
            @Param("businessMode") BusinessMode businessMode,
            @Param("keyword") String keyword);

    int resubmitRejected(
            @Param("id") long id,
            @Param("companyName") String companyName,
            @Param("licenseNo") String licenseNo,
            @Param("licenseFileKey") String licenseFileKey,
            @Param("contactName") String contactName,
            @Param("shopName") String shopName,
            @Param("businessMode") BusinessMode businessMode,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);

    int reviewPending(
            @Param("id") long id,
            @Param("status") ApplicationStatus status,
            @Param("rejectReason") String rejectReason,
            @Param("reviewedBy") Long reviewedBy,
            @Param("reviewedAt") LocalDateTime reviewedAt,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);

    int updateMerchantId(
            @Param("id") long id,
            @Param("merchantId") long merchantId,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);
}
