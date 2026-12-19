package com.chainstore.platform.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户套餐资源用量响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantUsageRspDTO {

    /** 门店 + 仓库数。 */
    private Integer locationCount;
    /** 商品数；商品模块上线前为 null。 */
    private Integer productCount;
}
