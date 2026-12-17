package com.chainstore.order.service;

import com.chainstore.order.bo.AfterSaleApplicationBO;
import com.chainstore.order.bo.AfterSaleSelectionBO;
import com.chainstore.order.enums.AfterSaleType;
import java.util.List;

public interface AfterSaleApplyService {

    /**
     * 仅供订单编排层在 READ_COMMITTED 写事务内调用，customerId 取自认证身份。
     * 免审申请须由调用方在同一事务内登记退款或处理零现金退款，失败时整笔回滚。
     */
    AfterSaleApplicationBO apply(long shopId, long customerId, AfterSaleType type,
                                 List<AfterSaleSelectionBO> items, String reason, String description);
}
