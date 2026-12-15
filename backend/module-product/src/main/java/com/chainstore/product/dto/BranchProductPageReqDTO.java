package com.chainstore.product.dto;

import com.chainstore.common.web.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 门店商品分页查询。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class BranchProductPageReqDTO extends PageQuery {

    @Schema(description = "门店（店长只能查本店）")
    @NotNull(message = "请选择门店")
    private Long locationId;

    @Schema(description = "标题关键字")
    private String keyword;
}
