package com.chainstore.fulfillment.internal.freight;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;

/** 运费规则。{@code regionCodes} 是 JSON 数组字符串（省级编码），由服务层读写。 */
@TableName("ful_freight_rule")
public class FreightRule extends MerchantEntity {

    private Long templateId;
    private String regionCodes;
    @TableField("is_default")
    private Boolean isDefault;
    private Integer firstUnit;
    private Long firstFee;
    private Integer additionalUnit;
    private Long additionalFee;
    private Boolean deliverable;
    @TableLogic
    private Boolean deleted;

    public Long getTemplateId() {
        return templateId;
    }

    public void setTemplateId(Long templateId) {
        this.templateId = templateId;
    }

    public String getRegionCodes() {
        return regionCodes;
    }

    public void setRegionCodes(String regionCodes) {
        this.regionCodes = regionCodes;
    }

    public Boolean getIsDefault() {
        return isDefault;
    }

    public void setIsDefault(Boolean isDefault) {
        this.isDefault = isDefault;
    }

    public Integer getFirstUnit() {
        return firstUnit;
    }

    public void setFirstUnit(Integer firstUnit) {
        this.firstUnit = firstUnit;
    }

    public Long getFirstFee() {
        return firstFee;
    }

    public void setFirstFee(Long firstFee) {
        this.firstFee = firstFee;
    }

    public Integer getAdditionalUnit() {
        return additionalUnit;
    }

    public void setAdditionalUnit(Integer additionalUnit) {
        this.additionalUnit = additionalUnit;
    }

    public Long getAdditionalFee() {
        return additionalFee;
    }

    public void setAdditionalFee(Long additionalFee) {
        this.additionalFee = additionalFee;
    }

    public Boolean getDeliverable() {
        return deliverable;
    }

    public void setDeliverable(Boolean deliverable) {
        this.deliverable = deliverable;
    }

    public Boolean getDeleted() {
        return deleted;
    }

    public void setDeleted(Boolean deleted) {
        this.deleted = deleted;
    }
}
