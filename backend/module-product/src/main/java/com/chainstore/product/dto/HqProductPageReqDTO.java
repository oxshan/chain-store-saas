package com.chainstore.product.dto;

import com.chainstore.common.web.PageQuery;
import com.chainstore.product.enums.ProductStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 总部商品分页查询。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class HqProductPageReqDTO extends PageQuery {

    @Schema(description = "标题关键字")
    private String keyword;

    @Schema(description = "分类；一级分类包含其下二级分类的商品")
    private Long categoryId;

    @Schema(description = "上下架状态，不传 = 全部")
    private ProductStatus status;
}
