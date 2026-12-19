package com.chainstore.fulfillment.model;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 运费规则。{@code regionCodes} 是 JSON 数组字符串（省级编码），由服务层读写。 */
@Data
@EqualsAndHashCode(callSuper = true)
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
}
