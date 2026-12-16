package com.chainstore.order.controller;

import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.order.dto.AfterSaleDetailRspDTO;
import com.chainstore.order.dto.AfterSaleSummaryRspDTO;
import com.chainstore.order.dto.MerchantAfterSalePageReqDTO;
import com.chainstore.order.service.AfterSaleQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "商户售后查询")
@RestController
@RequestMapping("/api/merchant/v1/after-sales")
@RequiredArgsConstructor
public class MerchantAfterSaleQueryController {
    private final AfterSaleQueryService service;

    @Operation(summary = "分页查询授权门店售后单，待审核数量使用 status=PENDING_REVIEW 的 total")
    @RequirePermission("after-sale:view")
    @GetMapping
    public ApiResponse<PageResult<AfterSaleSummaryRspDTO>> list(@Valid MerchantAfterSalePageReqDTO query) {
        return ApiResponse.ok(service.pageMerchant(query));
    }

    @Operation(summary = "查询授权门店售后详情与寄回轨迹")
    @RequirePermission("after-sale:view")
    @GetMapping("/{id}")
    public ApiResponse<AfterSaleDetailRspDTO> detail(@PathVariable long id) {
        return ApiResponse.ok(service.merchantDetail(id));
    }
}
