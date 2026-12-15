package com.chainstore.marketing.service;

import com.chainstore.common.web.CursorPageResult;
import com.chainstore.marketing.dto.MallCouponTemplateRspDTO;
import com.chainstore.marketing.dto.MallFullReductionRspDTO;
import com.chainstore.marketing.dto.MallMemberCouponQueryReqDTO;
import com.chainstore.marketing.dto.MallMemberCouponRspDTO;
import java.util.List;

public interface MallMarketingService {

    List<MallCouponTemplateRspDTO> listClaimableCoupons(String shopCode, Long customerId);

    MallMemberCouponRspDTO claimCoupon(String shopCode, long customerId, long templateId);

    CursorPageResult<MallMemberCouponRspDTO> myCoupons(
            String shopCode, long customerId, MallMemberCouponQueryReqDTO query);

    List<MallFullReductionRspDTO> listActiveFullReductions(String shopCode, Long storeId);
}
