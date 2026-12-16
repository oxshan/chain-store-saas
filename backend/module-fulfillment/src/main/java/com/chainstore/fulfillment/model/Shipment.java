package com.chainstore.fulfillment.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 包裹实体（{@code ful_shipment}）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ful_shipment")
public class Shipment extends MerchantEntity {

    private Long shopOrderId;
    private String shipmentType;
    private Long afterSaleId;
    private Integer packageSeq;
    private String companyCode;
    private String waybillNo;
    private Long shippedBy;
    private LocalDateTime shippedAt;
    private Boolean trackSubscribed;
    private String trackState;
    private String trackStateName;
    private LocalDateTime lastTrackAt;
    private LocalDateTime signedAt;
}
