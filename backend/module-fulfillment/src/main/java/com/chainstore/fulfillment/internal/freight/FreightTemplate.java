package com.chainstore.fulfillment.internal.freight;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.fulfillment.api.FreightChargeType;

/** 运费模板（商户业务表）。 */
@TableName("ful_freight_template")
public class FreightTemplate extends MerchantEntity {

    private String name;
    private FreightChargeType chargeType;
    private Long freeThresholdAmount;
    @TableLogic
    private Boolean deleted;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public FreightChargeType getChargeType() {
        return chargeType;
    }

    public void setChargeType(FreightChargeType chargeType) {
        this.chargeType = chargeType;
    }

    public Long getFreeThresholdAmount() {
        return freeThresholdAmount;
    }

    public void setFreeThresholdAmount(Long freeThresholdAmount) {
        this.freeThresholdAmount = freeThresholdAmount;
    }

    public Boolean getDeleted() {
        return deleted;
    }

    public void setDeleted(Boolean deleted) {
        this.deleted = deleted;
    }
}
