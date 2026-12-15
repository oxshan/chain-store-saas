package com.chainstore.product.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.common.web.CursorQuery;
import com.chainstore.product.dto.MallCategoryRspDTO;
import com.chainstore.product.dto.MallProductCardRspDTO;
import com.chainstore.product.dto.MallProductDetailRspDTO;
import com.chainstore.product.service.MallProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "商品浏览", description = "免登录。按所选门店和商户库存模式取商品：共享库存为总部商品，独立库存为门店副本。不含库存")
@RestController
@RequestMapping("/api/mall/v1/{shopCode}")
public class MallProductController {

    private final MallProductService products;

    public MallProductController(MallProductService products) {
        this.products = products;
    }

    @Operation(summary = "分类树")
    @GetMapping("/categories")
    public ApiResponse<List<MallCategoryRspDTO>> categories(@PathVariable String shopCode) {
        return ApiResponse.ok(products.categories(shopCode));
    }

    @Operation(summary = "门店在售商品", description = "无限滚动；一级分类包含其下二级分类的商品")
    @GetMapping("/products")
    public ApiResponse<CursorPageResult<MallProductCardRspDTO>> list(@PathVariable String shopCode,
            @Parameter(description = "顾客当前选择的门店") @RequestParam long locationId,
            @RequestParam(required = false) Long categoryId, @ParameterObject CursorQuery query) {
        return ApiResponse.ok(products.list(shopCode, locationId, categoryId, query.getCursor(), query.getPageSize()));
    }

    @Operation(summary = "商品详情", description = "商品不存在、不在售或该门店没有这个商品时返回 143001")
    @GetMapping("/products/{hqProductId}")
    public ApiResponse<MallProductDetailRspDTO> detail(@PathVariable String shopCode, @PathVariable long hqProductId,
            @Parameter(description = "顾客当前选择的门店") @RequestParam long locationId) {
        return ApiResponse.ok(products.detail(shopCode, locationId, hqProductId));
    }
}
