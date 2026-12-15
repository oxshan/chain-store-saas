package com.chainstore.auth.controller;

import com.chainstore.auth.dto.StaffCreateReqDTO;
import com.chainstore.auth.dto.StaffPageReqDTO;
import com.chainstore.auth.dto.StaffRspDTO;
import com.chainstore.auth.dto.StaffStatusReqDTO;
import com.chainstore.auth.dto.StaffUpdateReqDTO;
import com.chainstore.auth.service.MerchantStaffService;
import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "员工管理", description = "老板 / 管理员管理全部员工；店长只能管理本店店员、只能分配店员角色（越权 403）")
@RestController
@RequestMapping("/api/merchant/v1/staff")
public class MerchantStaffController {

    private final MerchantStaffService service;

    public MerchantStaffController(MerchantStaffService service) {
        this.service = service;
    }

    @Operation(summary = "员工列表", description = "排序字段：createdAt、id；默认 createdAt,desc。店长只看到本店店员")
    @RequirePermission("staff:view")
    @GetMapping
    public ApiResponse<PageResult<StaffRspDTO>> list(@ParameterObject StaffPageReqDTO query) {
        return ApiResponse.ok(service.list(query));
    }

    @Operation(summary = "添加员工",
            description = "手机号已有账号（在别的商户任职）时复用，沿用原姓名；新账号没有密码，员工首次用验证码登录后设置")
    @RequirePermission("staff:manage")
    @PostMapping
    public ApiResponse<StaffRspDTO> create(@Valid @RequestBody StaffCreateReqDTO request) {
        return ApiResponse.ok(service.create(request));
    }

    @Operation(summary = "修改角色与门店", description = "改角色后该员工需要重新登录")
    @RequirePermission("staff:manage")
    @PutMapping("/{id}")
    public ApiResponse<StaffRspDTO> update(@PathVariable long id, @Valid @RequestBody StaffUpdateReqDTO request) {
        return ApiResponse.ok(service.update(id, request));
    }

    @Operation(summary = "启用 / 停用员工", description = "停用后该员工的登录立即失效")
    @RequirePermission("staff:manage")
    @PatchMapping("/{id}/status")
    public ApiResponse<StaffRspDTO> updateStatus(@PathVariable long id, @Valid @RequestBody StaffStatusReqDTO request) {
        return ApiResponse.ok(service.updateStatus(id, request.getStatus()));
    }
}
