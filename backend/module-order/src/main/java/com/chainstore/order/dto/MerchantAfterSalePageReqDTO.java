package com.chainstore.order.dto;

import com.chainstore.common.web.PageQuery;
import com.chainstore.order.enums.AfterSaleStatus;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class MerchantAfterSalePageReqDTO extends PageQuery {
    private AfterSaleStatus status;
    @Positive(message = "门店编号必须为正数")
    private Long storeId;
    @Positive(message = "门店编号必须为正数")
    private Long locationId;
    @Size(max = 64, message = "售后单号过长")
    private String afterSaleNo;
    @Size(max = 64, message = "订单号过长")
    private String orderNo;
}
