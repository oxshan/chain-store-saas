package com.chainstore.product.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.product.dto.BranchLocationRspDTO;
import com.chainstore.product.dto.BranchProductFollowReqDTO;
import com.chainstore.product.dto.BranchProductListRspDTO;
import com.chainstore.product.dto.BranchProductPageReqDTO;
import com.chainstore.product.dto.BranchProductRspDTO;
import com.chainstore.product.dto.BranchProductUpdateReqDTO;
import com.chainstore.product.service.BranchProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "门店商品", description = "门店副本：店长只能操作本店，只能改总部同步策略开放的字段")
@RestController
@RequestMapping("/api/merchant/v1/branch-products")
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'STORE_MANAGER')")
public class MerchantBranchProductController {

    private final BranchProductService branchProducts;

    public MerchantBranchProductController(BranchProductService branchProducts) {
        this.branchProducts = branchProducts;
    }

    @Operation(summary = "可管理的门店", description = "当前员工能访问的、可接收下发的门店")
    @GetMapping("/locations")
    public ApiResponse<List<BranchLocationRspDTO>> locations() {
        return ApiResponse.ok(branchProducts.locations());
    }

    @Operation(summary = "门店商品列表", description = "按 sort 升序；店长查别的门店返回 403")
    @GetMapping
    public ApiResponse<PageResult<BranchProductListRspDTO>> page(@Valid @ParameterObject BranchProductPageReqDTO req) {
        return ApiResponse.ok(branchProducts.page(req));
    }

    @Operation(summary = "门店商品详情", description = "本店值、总部值、可改字段与已改字段")
    @GetMapping("/{id}")
    public ApiResponse<BranchProductRspDTO> get(@PathVariable long id) {
        return ApiResponse.ok(branchProducts.get(id));
    }

    @Operation(summary = "修改门店商品", description = "只传要改的字段；有字段不在同步策略内时整个请求被拒绝（142008）。"
            + "改过的字段记为已改，总部普通更新不再覆盖")
    @PutMapping("/{id}")
    public ApiResponse<BranchProductRspDTO> update(@PathVariable long id, @Valid @RequestBody BranchProductUpdateReqDTO req) {
        return ApiResponse.ok(branchProducts.update(id, req));
    }

    @Operation(summary = "恢复跟随总部", description = "可指定字段（不传 = 全部），立即与总部一致")
    @PostMapping("/{id}/follow-hq")
    public ApiResponse<BranchProductRspDTO> followHq(@PathVariable long id,
            @Valid @RequestBody(required = false) BranchProductFollowReqDTO req) {
        return ApiResponse.ok(branchProducts.followHq(id, req));
    }
}
