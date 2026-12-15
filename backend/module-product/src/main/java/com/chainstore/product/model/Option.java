package com.chainstore.product.model;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.product.api.dto.OptionType;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 加购选项（prd_option）：蜡烛、生日牌文字等，第一期不加价。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("prd_option")
public class Option extends MerchantEntity {

    private Long productId;
    private String name;
    private OptionType type;
    private Boolean required;
    /** 可选值的 JSON 数组；TEXT 为 [] */
    private String choices;
    /** 副本指向总部加购项；总部为 0 */
    private Long sourceOptionId;
    @TableLogic
    private Boolean deleted;
}
