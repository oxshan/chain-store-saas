package com.chainstore.auth.controller;

import com.chainstore.auth.dto.CustomerProfileUpdateReqDTO;
import com.chainstore.auth.dto.CustomerRspDTO;
import com.chainstore.auth.service.CustomerService;
import com.chainstore.auth.service.ShopAccessService;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "顾客资料")
@RestController
@RequestMapping("/api/mall/v1/{shopCode}/me")
@PreAuthorize("hasAuthority('REALM_CUSTOMER')")
public class MallMeController {

    private final ShopAccessService shops;
    private final CustomerService customers;

    public MallMeController(ShopAccessService shops, CustomerService customers) {
        this.shops = shops;
        this.customers = customers;
    }

    @Operation(summary = "当前顾客")
    @GetMapping
    public ApiResponse<CustomerRspDTO> me(@PathVariable String shopCode, @AuthenticationPrincipal LoginUser user) {
        shops.require(shopCode);
        return ApiResponse.ok(customers.profile(user.userId()));
    }

    @Operation(summary = "修改昵称、头像", description = "整体更新：avatarKey 传 null 表示不设置头像")
    @PutMapping
    public ApiResponse<CustomerRspDTO> update(@PathVariable String shopCode, @AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody CustomerProfileUpdateReqDTO request) {
        shops.require(shopCode);
        return ApiResponse.ok(customers.updateProfile(user.userId(), request));
    }
}
