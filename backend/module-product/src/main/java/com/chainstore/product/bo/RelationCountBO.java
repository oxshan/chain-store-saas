package com.chainstore.product.bo;

import lombok.Data;

/** 按总部商品或按门店汇总的副本数（分组统计结果）。 */
@Data
public class RelationCountBO {

    /** 分组键：总部商品 ID 或门店 ID */
    private Long groupId;
    private Integer total;
    private Integer pending;
    private Integer failed;
}
