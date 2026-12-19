package com.chainstore.platform.service;

import com.chainstore.common.storage.ObjectStorage.PresignedUpload;
import com.chainstore.common.web.PageResult;
import com.chainstore.platform.dto.ApplicationApproveReqDTO;
import com.chainstore.platform.dto.ApplicationApproveRspDTO;
import com.chainstore.platform.dto.ApplicationDetailRspDTO;
import com.chainstore.platform.dto.ApplicationListItemRspDTO;
import com.chainstore.platform.dto.ApplicationPageReqDTO;
import com.chainstore.platform.dto.ApplicationProgressRspDTO;
import com.chainstore.platform.dto.ApplicationSubmitReqDTO;
import com.chainstore.platform.dto.ApplicationSubmitRspDTO;

/** 入驻申请服务：提交 / 进度查询（免登录），平台审核通过 / 驳回。 */
public interface ApplicationService {

    String TARGET_APPLICATION = "MERCHANT_APPLICATION";

    /** 生成营业执照直传地址（私有桶）。 */
    PresignedUpload licenseUploadUrl(String contentType, long size, String clientIp);

    /** 提交入驻申请（被驳回时在原记录上重新提交）。 */
    ApplicationSubmitRspDTO submit(ApplicationSubmitReqDTO request);

    /** 给申请人发送进度查询短信验证码，返回冷却秒数。 */
    int sendProgressCode(String phone, String clientIp);

    /** 申请人校验短信验证码后查询最近一次申请进度。 */
    ApplicationProgressRspDTO progress(String phone, String code);

    /** 平台后台：入驻申请分页列表。 */
    PageResult<ApplicationListItemRspDTO> page(ApplicationPageReqDTO query);

    /** 平台后台：入驻申请详情。 */
    ApplicationDetailRspDTO detail(long id);

    /** 平台后台：审核通过并自动开通商户。 */
    ApplicationApproveRspDTO approve(long id, ApplicationApproveReqDTO request);

    /** 平台后台：驳回入驻申请。 */
    void reject(long id, String reason);
}
