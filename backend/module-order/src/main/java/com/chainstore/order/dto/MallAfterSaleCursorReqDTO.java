package com.chainstore.order.dto;

import com.chainstore.common.web.CursorQuery;
import com.chainstore.order.enums.AfterSaleStatus;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class MallAfterSaleCursorReqDTO extends CursorQuery {
    private AfterSaleStatus status;
    @Size(max = 64, message = "售后单号过长")
    private String afterSaleNo;
    @Size(max = 64, message = "订单号过长")
    private String orderNo;
}
