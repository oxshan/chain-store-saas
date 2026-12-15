package com.chainstore.product.bo;

import lombok.Data;

/** 某个分类下的总部商品数（分组统计结果）。 */
@Data
public class CategoryCountBO {

    private Long categoryId;
    private Long productCount;
}
