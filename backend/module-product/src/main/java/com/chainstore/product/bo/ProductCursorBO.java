package com.chainstore.product.bo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端商品列表的游标：上一页最后一条的排序值和总部商品 ID（排序为 sort 升序、总部商品 ID 倒序）。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProductCursorBO {

    private Integer sort;
    private Long hqProductId;
}
