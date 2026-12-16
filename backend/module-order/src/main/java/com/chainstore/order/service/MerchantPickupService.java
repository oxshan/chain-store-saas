package com.chainstore.order.service;

import com.chainstore.common.web.PageResult;
import com.chainstore.order.dto.PickupPreviewRspDTO;
import com.chainstore.order.dto.PickupRecordPageReqDTO;
import com.chainstore.order.dto.PickupRecordRspDTO;
import com.chainstore.order.dto.PickupVerifyReqDTO;
import com.chainstore.order.dto.PickupVerifyRspDTO;

/** 商户后台 / 店员端自提核销服务。 */
public interface MerchantPickupService {

    /** 按 12 位核销码查询待核销预览。 */
    PickupPreviewRspDTO previewByCode(String code);

    /** 确认核销自提码并推进订单状态为 RECEIVED。 */
    PickupVerifyRspDTO verify(PickupVerifyReqDTO request);

    /** 分页查询当前员工有权限门店范围内的已核销记录。 */
    PageResult<PickupRecordRspDTO> listVerifiedRecords(PickupRecordPageReqDTO request);
}
