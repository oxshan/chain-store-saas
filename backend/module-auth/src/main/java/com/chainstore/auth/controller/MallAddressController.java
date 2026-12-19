package com.chainstore.auth.controller;

import com.chainstore.auth.dto.CustomerAddressReqDTO;
import com.chainstore.auth.dto.CustomerAddressRspDTO;
import com.chainstore.auth.service.CustomerAddressService;
import com.chainstore.auth.service.ShopAccessService;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "收货地址", description = "地址跟着顾客账号走，在所有店铺通用；只能看到和修改自己的")
@RestController
@RequestMapping("/api/mall/v1/{shopCode}/addresses")
@PreAuthorize("hasAuthority('REALM_CUSTOMER')")
public class MallAddressController {

    private final ShopAccessService shops;
    private final CustomerAddressService addresses;

    public MallAddressController(ShopAccessService shops, CustomerAddressService addresses) {
        this.shops = shops;
        this.addresses = addresses;
    }

    @Operation(summary = "我的收货地址", description = "默认地址排在最前；最多 20 个，不分页")
    @GetMapping
    public ApiResponse<List<CustomerAddressRspDTO>> list(@PathVariable String shopCode,
            @AuthenticationPrincipal LoginUser user) {
        shops.require(shopCode);
        return ApiResponse.ok(addresses.list(user.userId()));
    }

    @Operation(summary = "新增收货地址", description = "第一个地址自动成为默认地址；超过 20 个返回 122005")
    @PostMapping
    public ApiResponse<CustomerAddressRspDTO> create(@PathVariable String shopCode,
            @AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody CustomerAddressReqDTO request) {
        shops.require(shopCode);
        return ApiResponse.ok(addresses.create(user.userId(), request));
    }

    @Operation(summary = "修改收货地址", description = "整体更新")
    @PutMapping("/{id}")
    public ApiResponse<CustomerAddressRspDTO> update(@PathVariable String shopCode, @PathVariable long id,
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody CustomerAddressReqDTO request) {
        shops.require(shopCode);
        return ApiResponse.ok(addresses.update(user.userId(), id, request));
    }

    @Operation(summary = "删除收货地址")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable String shopCode, @PathVariable long id,
            @AuthenticationPrincipal LoginUser user) {
        shops.require(shopCode);
        addresses.delete(user.userId(), id);
        return ApiResponse.ok();
    }

    @Operation(summary = "设为默认地址", description = "原来的默认地址自动取消")
    @PatchMapping("/{id}/default")
    public ApiResponse<CustomerAddressRspDTO> setDefault(@PathVariable String shopCode, @PathVariable long id,
            @AuthenticationPrincipal LoginUser user) {
        shops.require(shopCode);
        return ApiResponse.ok(addresses.setDefault(user.userId(), id));
    }
}
