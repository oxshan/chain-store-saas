package com.chainstore.product.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.product.dto.DistributeTargetRspDTO;
import com.chainstore.product.dto.HqProductDistributeReqDTO;
import com.chainstore.product.dto.HqProductListRspDTO;
import com.chainstore.product.dto.HqProductPageReqDTO;
import com.chainstore.product.dto.HqProductRspDTO;
import com.chainstore.product.dto.HqProductSaveReqDTO;
import com.chainstore.product.dto.HqProductStatusReqDTO;
import com.chainstore.product.dto.HqProductStatusRspDTO;
import com.chainstore.product.dto.SyncTaskIdRspDTO;
import com.chainstore.product.service.HqProductService;
import com.chainstore.product.service.ProductSyncService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "总部商品库", description = "商品、SKU、加购项。老板和管理员可用")
@RestController
@RequestMapping("/api/merchant/v1/hq-products")
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
public class MerchantHqProductController {

    private final HqProductService products;
    private final ProductSyncService sync;

    public MerchantHqProductController(HqProductService products, ProductSyncService sync) {
        this.products = products;
        this.sync = sync;
    }

    @Operation(summary = "可下发的门店", description = "总分关系正常、营业中的门店，带已下发商品数。仅连锁 + 独立库存（否则 142007）")
    @GetMapping("/distribute-targets")
    public ApiResponse<List<DistributeTargetRspDTO>> distributeTargets() {
        return ApiResponse.ok(sync.targets());
    }

    @Operation(summary = "下发到门店", description = "为每个门店复制商品 / SKU / 加购项（副本库存为 0），异步执行；返回同步任务 ID。"
            + "已同步到最新版本的门店直接计为成功")
    @PostMapping("/distribute")
    public ApiResponse<SyncTaskIdRspDTO> distribute(@Valid @RequestBody HqProductDistributeReqDTO req) {
        return ApiResponse.ok(sync.distribute(req));
    }

    @Operation(summary = "总部商品列表", description = "sort 白名单：sort、updatedAt、createdAt、id；默认 sort 升序、id 倒序")
    @GetMapping
    public ApiResponse<PageResult<HqProductListRspDTO>> page(@ParameterObject HqProductPageReqDTO req) {
        return ApiResponse.ok(products.page(req));
    }

    @Operation(summary = "总部商品详情", description = "含全部 SKU（含停用的）和加购项")
    @GetMapping("/{id}")
    public ApiResponse<HqProductRspDTO> get(@PathVariable long id) {
        return ApiResponse.ok(products.get(id));
    }

    @Operation(summary = "新建总部商品", description = "超过套餐商品数上限返回 142003；新商品各库存点库存为 0")
    @PostMapping
    public ApiResponse<HqProductRspDTO> create(@Valid @RequestBody HqProductSaveReqDTO req) {
        return ApiResponse.ok(products.create(req));
    }

    @Operation(summary = "修改总部商品", description = "整体保存；内容版本 +1。不在列表里的 SKU 停用、加购项删除。"
            + "独立库存模式下按同步策略同步到门店副本（门店改过的字段不覆盖；forceOverwrite = true 时全部覆盖），返回 syncTaskId")
    @PutMapping("/{id}")
    public ApiResponse<HqProductRspDTO> update(@PathVariable long id, @Valid @RequestBody HqProductSaveReqDTO req) {
        return ApiResponse.ok(products.update(id, req));
    }

    @Operation(summary = "批量上下架", description = "不存在或别的商户的商品忽略；返回实际变化的数量")
    @PatchMapping("/status")
    public ApiResponse<HqProductStatusRspDTO> updateStatus(@Valid @RequestBody HqProductStatusReqDTO req) {
        return ApiResponse.ok(products.updateStatus(req));
    }
}
