package com.chainstore.order.controller;

import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.order.dto.PickupPreviewRspDTO;
import com.chainstore.order.dto.PickupRecordPageReqDTO;
import com.chainstore.order.dto.PickupRecordRspDTO;
import com.chainstore.order.dto.PickupVerifyReqDTO;
import com.chainstore.order.dto.PickupVerifyRspDTO;
import com.chainstore.order.service.MerchantPickupService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 商户后台 / 店员 H5 共用的自提核销接口。 */
@Tag(name = "自提核销（商户端）")
@RestController
@RequestMapping("/api/merchant/v1/pickups")
@RequiredArgsConstructor
public class MerchantPickupController {

    private final MerchantPickupService merchantPickupService;

    @Operation(summary = "按 12 位核销码查询自提订单预览")
    @RequirePermission("pickup:verify")
    @GetMapping("/{code}")
    public ApiResponse<PickupPreviewRspDTO> preview(@PathVariable String code) {
        return ApiResponse.ok(merchantPickupService.previewByCode(code));
    }

    @Operation(summary = "确认核销自提码")
    @Idempotent
    @RequirePermission("pickup:verify")
    @PostMapping("/verify")
    public ApiResponse<PickupVerifyRspDTO> verify(@Valid @RequestBody PickupVerifyReqDTO request) {
        return ApiResponse.ok(merchantPickupService.verify(request));
    }

    @Operation(summary = "分页查询已核销记录")
    @RequirePermission("pickup:verify")
    @GetMapping("/records")
    public ApiResponse<PageResult<PickupRecordRspDTO>> records(PickupRecordPageReqDTO query) {
        return ApiResponse.ok(merchantPickupService.listVerifiedRecords(query));
    }
}
