package com.chainstore.product.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.product.dto.SyncPolicyOverrideRspDTO;
import com.chainstore.product.dto.SyncPolicyRspDTO;
import com.chainstore.product.dto.SyncPolicySaveReqDTO;
import com.chainstore.product.dto.SyncPolicySaveRspDTO;
import com.chainstore.product.service.SyncPolicyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "商品同步策略", description = "门店可改哪些字段、新商品是否自动下发。老板和管理员可用")
@RestController
@RequestMapping("/api/merchant/v1/sync-policy")
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
public class MerchantSyncPolicyController {

    private final SyncPolicyService policies;

    public MerchantSyncPolicyController(SyncPolicyService policies) {
        this.policies = policies;
    }

    @Operation(summary = "当前同步策略", description = "没设置过时为默认：门店可改售价、上下架，不自动下发")
    @GetMapping
    public ApiResponse<SyncPolicyRspDTO> get() {
        return ApiResponse.ok(policies.get());
    }

    @Operation(summary = "保存同步策略", description = "取消门店某字段的权限时，revokedFieldAction = RESTORE_HQ 会生成强制覆盖任务，"
            + "把门店改过的值恢复为总部值；默认 KEEP 保留门店现值，仅禁止继续修改")
    @PutMapping
    public ApiResponse<SyncPolicySaveRspDTO> save(@Valid @RequestBody SyncPolicySaveReqDTO req) {
        return ApiResponse.ok(policies.save(req));
    }

    @Operation(summary = "门店改过这些字段的情况", description = "收紧策略前的确认弹窗用：有多少门店、多少门店商品改过")
    @GetMapping("/overrides")
    public ApiResponse<SyncPolicyOverrideRspDTO> overrides(@RequestParam List<String> fields) {
        return ApiResponse.ok(policies.overrides(fields));
    }
}
