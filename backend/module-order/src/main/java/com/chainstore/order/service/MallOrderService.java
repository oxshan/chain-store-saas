package com.chainstore.order.service;

import com.chainstore.common.web.CursorPageResult;
import com.chainstore.order.dto.MallOrderConfirmReceiveRspDTO;
import com.chainstore.order.dto.MallOrderCursorReqDTO;
import com.chainstore.order.dto.MallOrderDetailRspDTO;
import com.chainstore.order.dto.MallOrderListItemRspDTO;

/** C 端 H5 我的订单查询、详情、确认收货与软删服务。 */
public interface MallOrderService {

    /** 游标分页查询当前顾客在当前店铺下的可见订单。 */
    CursorPageResult<MallOrderListItemRspDTO> listOrders(
            String shopCode, long customerId, MallOrderCursorReqDTO request);

    /** 查询当前顾客本人的订单详情。 */
    MallOrderDetailRspDTO getDetail(String shopCode, long shopOrderId, long customerId);

    /** 买家确认收货（仅本人 SHIPPED 状态可确认）。 */
    MallOrderConfirmReceiveRspDTO confirmReceive(String shopCode, long shopOrderId, long customerId);

    /** 买家软隐藏终态订单（visible = 0）。 */
    void softDelete(String shopCode, long shopOrderId, long customerId);
}
