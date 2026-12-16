package com.chainstore.fulfillment.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 物流轨迹实体（{@code ful_shipment_trace}）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ful_shipment_trace")
public class ShipmentTrace extends MerchantEntity {

    private Long shipmentId;
    private LocalDateTime traceTime;
    private String context;
    private String state;
    private String areaName;
    private String traceHash;
}
