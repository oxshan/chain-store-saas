package com.chainstore.order.controller;

import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.order.dto.CartAddReqDTO;
import com.chainstore.order.dto.CartRspDTO;
import com.chainstore.order.dto.CartSelectionReqDTO;
import com.chainstore.order.dto.CartStoreReqDTO;
import com.chainstore.order.dto.CartUpdateReqDTO;
import com.chainstore.order.service.CartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/mall/v1/{shopCode}/cart")
@PreAuthorize("hasAuthority('REALM_CUSTOMER')")
@Tag(name = "顾客购物车", description = "同一商户跨店共用，操作后返回当前门店的完整购物车。写操作每次使用新 UUID，同一次重试复用原键。")
@RequiredArgsConstructor
public class MallCartController {

    private static final String KEY_PATTERN = "[A-Za-z0-9_:.-]{8,128}";
    private final CartService carts;

    @GetMapping
    @Operation(summary = "按门店重算购物车、勾选汇总和履约分组")
    public ApiResponse<CartRspDTO> get(@PathVariable String shopCode, @AuthenticationPrincipal LoginUser user,
            @RequestParam @Positive(message = "门店 ID 必须为正数") long storeId) {
        return ApiResponse.ok(carts.get(shopCode, user.userId(), storeId));
    }

    @PostMapping("/items")
    @Idempotent
    @Parameter(name = "Idempotency-Key", in = ParameterIn.HEADER, required = true, schema = @Schema(pattern = KEY_PATTERN))
    @Operation(summary = "加入购物车", description = "同总部 SKU 和相同加购项累加件数并勾选")
    public ApiResponse<CartRspDTO> add(@PathVariable String shopCode, @AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody CartAddReqDTO request) {
        return ApiResponse.ok(carts.add(shopCode, user.userId(), request));
    }

    @PutMapping("/items/{id}")
    @Idempotent
    @Parameter(name = "Idempotency-Key", in = ParameterIn.HEADER, required = true, schema = @Schema(pattern = KEY_PATTERN))
    @Operation(summary = "修改件数或勾选状态", description = "件数为绝对值，未传或为 null 的字段不变")
    public ApiResponse<CartRspDTO> update(@PathVariable String shopCode, @AuthenticationPrincipal LoginUser user,
            @PathVariable @Positive(message = "购物车项 ID 必须为正数") long id,
            @Valid @RequestBody CartUpdateReqDTO request) {
        return ApiResponse.ok(carts.update(shopCode, user.userId(), id, request));
    }

    @PatchMapping("/selection")
    @Idempotent
    @Parameter(name = "Idempotency-Key", in = ParameterIn.HEADER, required = true, schema = @Schema(pattern = KEY_PATTERN))
    @Operation(summary = "全选或取消全选当前门店的有效商品")
    public ApiResponse<CartRspDTO> select(@PathVariable String shopCode, @AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody CartSelectionReqDTO request) {
        return ApiResponse.ok(carts.select(shopCode, user.userId(), request));
    }

    @DeleteMapping("/items/{id}")
    @Idempotent
    @Parameter(name = "Idempotency-Key", in = ParameterIn.HEADER, required = true, schema = @Schema(pattern = KEY_PATTERN))
    @Operation(summary = "删除单个购物车项")
    public ApiResponse<CartRspDTO> delete(@PathVariable String shopCode, @AuthenticationPrincipal LoginUser user,
            @PathVariable @Positive(message = "购物车项 ID 必须为正数") long id,
            @RequestParam @Positive(message = "门店 ID 必须为正数") long storeId) {
        return ApiResponse.ok(carts.delete(shopCode, user.userId(), id, storeId));
    }

    @PostMapping("/items/clear-invalid")
    @Idempotent
    @Parameter(name = "Idempotency-Key", in = ParameterIn.HEADER, required = true, schema = @Schema(pattern = KEY_PATTERN))
    @Operation(summary = "清理当前门店的失效商品")
    public ApiResponse<CartRspDTO> clearInvalid(@PathVariable String shopCode, @AuthenticationPrincipal LoginUser user,
            @Valid @RequestBody CartStoreReqDTO request) {
        return ApiResponse.ok(carts.clearInvalid(shopCode, user.userId(), request.getStoreId()));
    }
}
