package com.chainstore.order.dto;

import com.chainstore.common.web.CursorQuery;
import com.chainstore.order.enums.MallOrderTab;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** C 端 H5 我的订单列表游标分页查询参数。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class MallOrderCursorReqDTO extends CursorQuery {

    @Schema(description = "订单状态标签：ALL / PENDING_PAY / PENDING_SHIP / PENDING_RECEIVE / PENDING_PICKUP / COMPLETED",
            defaultValue = "ALL")
    private MallOrderTab tab = MallOrderTab.ALL;
}
