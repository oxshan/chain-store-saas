package com.chainstore.order.service;

import com.chainstore.common.web.PageResult;
import com.chainstore.order.dto.MerchantOrderDetailRspDTO;
import com.chainstore.order.dto.MerchantOrderListItemRspDTO;
import com.chainstore.order.dto.MerchantOrderPageReqDTO;
import com.chainstore.order.dto.SellerRemarkRspDTO;
import com.chainstore.order.dto.SellerRemarkUpdateReqDTO;

/** 商户后台店铺级订单查询与卖家备注服务。 */
public interface MerchantOrderService {

    /** 分页查询店铺级订单列表（严格按员工门店范围过滤）。 */
    PageResult<MerchantOrderListItemRspDTO> pageOrders(MerchantOrderPageReqDTO request);

    /** 查询店铺级订单完整详情（强校验门店权限）。 */
    MerchantOrderDetailRspDTO getDetail(long shopOrderId);

    /** 修改卖家备注并记录操作日志。 */
    SellerRemarkRspDTO updateSellerRemark(long shopOrderId, SellerRemarkUpdateReqDTO request);
}
