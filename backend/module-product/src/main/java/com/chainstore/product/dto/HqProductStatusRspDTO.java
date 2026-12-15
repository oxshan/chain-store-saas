package com.chainstore.product.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 批量上下架结果。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class HqProductStatusRspDTO {

    /** 状态实际发生变化的商品数（已是目标状态的、不存在的不计） */
    private Integer updatedCount;
}
