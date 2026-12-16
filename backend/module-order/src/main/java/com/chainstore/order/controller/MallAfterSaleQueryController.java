package com.chainstore.order.controller;

import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.order.dto.AfterSaleDetailRspDTO;
import com.chainstore.order.dto.AfterSaleSummaryRspDTO;
import com.chainstore.order.dto.MallAfterSaleCursorReqDTO;
import com.chainstore.order.service.AfterSaleQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "顾客售后查询")
@RestController
@RequestMapping("/api/mall/v1/{shopCode}/after-sales")
@PreAuthorize("hasAuthority('REALM_CUSTOMER')")
@RequiredArgsConstructor
public class MallAfterSaleQueryController {
    private final AfterSaleQueryService service;

    @Operation(summary = "游标分页查询我的售后单")
    @GetMapping
    public ApiResponse<CursorPageResult<AfterSaleSummaryRspDTO>> list(
            @PathVariable String shopCode, @AuthenticationPrincipal LoginUser user,
            @Valid MallAfterSaleCursorReqDTO query) {
        return ApiResponse.ok(service.listMall(shopCode, user.userId(), query));
    }

    @Operation(summary = "查询我的售后详情与寄回轨迹")
    @GetMapping("/{id}")
    public ApiResponse<AfterSaleDetailRspDTO> detail(
            @PathVariable String shopCode, @AuthenticationPrincipal LoginUser user, @PathVariable long id) {
        return ApiResponse.ok(service.mallDetail(shopCode, user.userId(), id));
    }
}
