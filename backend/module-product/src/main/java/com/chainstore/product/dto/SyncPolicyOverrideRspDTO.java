package com.chainstore.product.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 门店改过某些字段的情况（收紧策略前的确认弹窗用）。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SyncPolicyOverrideRspDTO {

    /** 有改过这些字段的门店数 */
    private Integer locationCount;
    /** 涉及的门店商品数 */
    private Integer productCount;
}
