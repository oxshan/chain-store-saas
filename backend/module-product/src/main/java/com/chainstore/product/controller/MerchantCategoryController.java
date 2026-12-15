package com.chainstore.product.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.product.dto.CategoryRspDTO;
import com.chainstore.product.dto.CategorySaveReqDTO;
import com.chainstore.product.service.CategoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "商品分类", description = "最多两级，总部与门店共用。老板和管理员可维护")
@RestController
@RequestMapping("/api/merchant/v1/categories")
public class MerchantCategoryController {

    private final CategoryService categories;

    public MerchantCategoryController(CategoryService categories) {
        this.categories = categories;
    }

    @Operation(summary = "分类树", description = "一级按 sort 升序，各自带二级；带每个分类下的总部商品数")
    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'STORE_MANAGER')")
    public ApiResponse<List<CategoryRspDTO>> tree() {
        return ApiResponse.ok(categories.tree());
    }

    @Operation(summary = "新建分类", description = "parentId 为一级分类时建二级分类；超过两级返回 142004")
    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ApiResponse<CategoryRspDTO> create(@Valid @RequestBody CategorySaveReqDTO req) {
        return ApiResponse.ok(categories.create(req));
    }

    @Operation(summary = "修改分类")
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ApiResponse<CategoryRspDTO> update(@PathVariable long id, @Valid @RequestBody CategorySaveReqDTO req) {
        return ApiResponse.ok(categories.update(id, req));
    }

    @Operation(summary = "删除分类", description = "有子分类（142005）或还有商品（142006）时不能删除")
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ApiResponse<Void> delete(@PathVariable long id) {
        categories.delete(id);
        return ApiResponse.ok();
    }
}
