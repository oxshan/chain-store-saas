package com.chainstore.order.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

@Data
@EqualsAndHashCode(callSuper = true)
@ToString(onlyExplicitlyIncluded = true)
@TableName("ord_after_sale")
public class AfterSale extends MerchantEntity {

    private String afterSaleNo;
    private Long shopOrderId;
    private Long locationId;
    private AfterSaleType type;
    private AfterSaleStatus status;
    private String reason;
    private String description;
    private Long refundAmount;
    private Integer refundPoints;
    private String returnCompanyCode;
    private String returnWaybillNo;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    private String rejectReason;
    private LocalDateTime refundedAt;
}
