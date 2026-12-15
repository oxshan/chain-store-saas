package com.chainstore.inventory.controller;

import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.inventory.dto.StockAdjustReqDTO;
import com.chainstore.inventory.dto.StockBatchInitReqDTO;
import com.chainstore.inventory.dto.StockBatchInitRspDTO;
import com.chainstore.inventory.dto.StockLedgerPageReqDTO;
import com.chainstore.inventory.dto.StockLedgerRspDTO;
import com.chainstore.inventory.dto.StockPageReqDTO;
import com.chainstore.inventory.dto.StockRspDTO;
import com.chainstore.inventory.dto.WarnThresholdUpdateReqDTO;
import com.chainstore.inventory.service.StockService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "库存管理", description = "商户后台库存查询、手工出入库、批量录入初始库存、预警值设置与库存流水")
@RestController
@RequestMapping("/api/merchant/v1/inventory")
public class MerchantInventoryController {

    private final StockService stockService;

    public MerchantInventoryController(StockService stockService) {
        this.stockService = stockService;
    }

    @Operation(summary = "库存列表", description = "按库存点、SKU、仅看预警筛选；sort 白名单：available、warnThreshold、updatedAt、skuId、id")
    @GetMapping("/stocks")
    @RequirePermission("inventory:view")
    public ApiResponse<PageResult<StockRspDTO>> pageStocks(@ParameterObject StockPageReqDTO query) {
        return ApiResponse.ok(stockService.pageStocks(query));
    }

    @Operation(summary = "手工入库 / 出库", description = "bizType 仅支持 MANUAL_IN / MANUAL_OUT；需要 Idempotency-Key")
    @PostMapping("/stocks/adjust")
    @RequirePermission("inventory:edit")
    @Idempotent
    public ApiResponse<StockLedgerRspDTO> adjust(
            @Valid @RequestBody StockAdjustReqDTO request,
            @AuthenticationPrincipal LoginUser loginUser) {
        return ApiResponse.ok(stockService.adjust(request, loginUser.userId()));
    }

    @Operation(summary = "批量录入初始库存", description = "单次最多 200 条，以 MANUAL_IN 写流水；需要 Idempotency-Key")
    @PostMapping("/stocks/batch-init")
    @RequirePermission("inventory:edit")
    @Idempotent
    public ApiResponse<StockBatchInitRspDTO> batchInit(
            @Valid @RequestBody StockBatchInitReqDTO request,
            @AuthenticationPrincipal LoginUser loginUser) {
        return ApiResponse.ok(stockService.batchInit(request, loginUser.userId()));
    }

    @Operation(summary = "设置预警值", description = "支持单条或批量设置；warnThreshold = 0 表示关闭预警；无记录时建可售 0 记录，不写流水")
    @PutMapping("/stocks/warn-threshold")
    @RequirePermission("inventory:edit")
    public ApiResponse<List<StockRspDTO>> updateWarnThreshold(
            @Valid @RequestBody WarnThresholdUpdateReqDTO request,
            @AuthenticationPrincipal LoginUser loginUser) {
        return ApiResponse.ok(stockService.updateWarnThreshold(request, loginUser.userId()));
    }

    @Operation(summary = "库存流水列表", description = "按库存点、SKU、业务类型、单号、时间筛选；sort 白名单：createdAt、id，默认按时间与 ID 倒序")
    @GetMapping("/ledgers")
    @RequirePermission("inventory:view")
    public ApiResponse<PageResult<StockLedgerRspDTO>> pageLedgers(@ParameterObject StockLedgerPageReqDTO query) {
        return ApiResponse.ok(stockService.pageLedgers(query));
    }
}
