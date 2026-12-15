package com.chainstore.product.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 可以开放给门店修改的字段。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SyncFieldRspDTO {

    /** 字段键，如 price、status、title */
    private String key;
    private String label;
}
