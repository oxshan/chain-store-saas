package com.chainstore.platform.bo;

import lombok.Data;

/** 套餐关联商户数统计结果。 */
@Data
public class PlanMerchantCountBO {

    private Long planId;
    private Integer cnt;
}
