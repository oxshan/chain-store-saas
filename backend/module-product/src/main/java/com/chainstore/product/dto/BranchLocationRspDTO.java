package com.chainstore.product.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 当前员工可以管理门店商品的门店。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BranchLocationRspDTO {

    private Long locationId;
    private String name;
    private String code;
}
