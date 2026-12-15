package com.chainstore.store.controller;

import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.store.api.BranchApi;
import com.chainstore.store.api.dto.BranchNode;
import com.chainstore.store.dto.LocationCreateReqDTO;
import com.chainstore.store.dto.LocationQueryReqDTO;
import com.chainstore.store.dto.LocationRspDTO;
import com.chainstore.store.dto.LocationStatusReqDTO;
import com.chainstore.store.dto.LocationUpdateReqDTO;
import com.chainstore.store.dto.PickupBlackoutCreateReqDTO;
import com.chainstore.store.dto.PickupBlackoutRspDTO;
import com.chainstore.store.dto.PickupSlotRuleRspDTO;
import com.chainstore.store.dto.PickupSlotRulesSaveReqDTO;
import com.chainstore.store.service.LocationService;
import com.chainstore.store.service.PickupSlotConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "门店与自提时段", description = "门店 / 仓库管理、总分关系树、门店自提时段规则与不可预约日期")
@RestController
@RequestMapping("/api/merchant/v1")
public class MerchantLocationController {

    private final LocationService locationService;
    private final PickupSlotConfigService pickupSlotConfigService;
    private final BranchApi branchApi;

    public MerchantLocationController(
            LocationService locationService,
            PickupSlotConfigService pickupSlotConfigService,
            BranchApi branchApi) {
        this.locationService = locationService;
        this.pickupSlotConfigService = pickupSlotConfigService;
        this.branchApi = branchApi;
    }

    @Operation(summary = "门店 / 仓库列表", description = "按员工可访问门店范围自动过滤，按编码升序")
    @GetMapping("/locations")
    @RequirePermission("store:view")
    public ApiResponse<List<LocationRspDTO>> list(@ParameterObject LocationQueryReqDTO query) {
        return ApiResponse.ok(locationService.list(query));
    }

    @Operation(summary = "门店 / 仓库详情")
    @GetMapping("/locations/{id}")
    @RequirePermission("store:view")
    public ApiResponse<LocationRspDTO> get(@PathVariable long id) {
        return ApiResponse.ok(locationService.get(id));
    }

    @Operation(summary = "新增门店 / 仓库", description = "同时写入总分关系；单店模式仅限 1 家门店且不支持仓库；受套餐 max_stores 限制")
    @PostMapping("/locations")
    @RequirePermission("store:edit")
    public ApiResponse<LocationRspDTO> create(@Valid @RequestBody LocationCreateReqDTO request) {
        return ApiResponse.ok(locationService.create(request));
    }

    @Operation(summary = "编辑门店 / 仓库")
    @PutMapping("/locations/{id}")
    @RequirePermission("store:edit")
    public ApiResponse<LocationRspDTO> update(@PathVariable long id, @Valid @RequestBody LocationUpdateReqDTO request) {
        return ApiResponse.ok(locationService.update(id, request));
    }

    @Operation(summary = "启用 / 停用门店或仓库", description = "共享库存模式的总部仓不可停用")
    @PatchMapping("/locations/{id}/status")
    @RequirePermission("store:edit")
    public ApiResponse<LocationRspDTO> updateStatus(
            @PathVariable long id, @Valid @RequestBody LocationStatusReqDTO request) {
        return ApiResponse.ok(locationService.updateStatus(id, request));
    }

    @Operation(summary = "总分关系树", description = "返回当前商户完整的总分关系树，商品下发选择门店用")
    @GetMapping("/branches/tree")
    @RequirePermission("store:view")
    public ApiResponse<List<BranchNode>> branchTree() {
        return ApiResponse.ok(branchApi.tree());
    }

    @Operation(summary = "查询门店自提时段规则")
    @GetMapping("/locations/{id}/pickup-slot-rules")
    @RequirePermission("store:view")
    public ApiResponse<List<PickupSlotRuleRspDTO>> listPickupSlotRules(@PathVariable long id) {
        return ApiResponse.ok(pickupSlotConfigService.listRules(id));
    }

    @Operation(summary = "保存门店自提时段规则", description = "全量覆盖门店的时段规则；同一星期内时段不能重叠")
    @PutMapping("/locations/{id}/pickup-slot-rules")
    @RequirePermission("store:pickup-settings")
    public ApiResponse<List<PickupSlotRuleRspDTO>> savePickupSlotRules(
            @PathVariable long id, @Valid @RequestBody PickupSlotRulesSaveReqDTO request) {
        return ApiResponse.ok(pickupSlotConfigService.saveRules(id, request));
    }

    @Operation(summary = "查询门店不可预约日期")
    @GetMapping("/locations/{id}/pickup-blackouts")
    @RequirePermission("store:view")
    public ApiResponse<List<PickupBlackoutRspDTO>> listPickupBlackouts(@PathVariable long id) {
        return ApiResponse.ok(pickupSlotConfigService.listBlackouts(id));
    }

    @Operation(summary = "新增门店不可预约日期")
    @PostMapping("/locations/{id}/pickup-blackouts")
    @RequirePermission("store:pickup-settings")
    public ApiResponse<PickupBlackoutRspDTO> createPickupBlackout(
            @PathVariable long id, @Valid @RequestBody PickupBlackoutCreateReqDTO request) {
        return ApiResponse.ok(pickupSlotConfigService.createBlackout(id, request));
    }

    @Operation(summary = "删除门店不可预约日期")
    @DeleteMapping("/locations/{id}/pickup-blackouts/{blackoutId}")
    @RequirePermission("store:pickup-settings")
    public ApiResponse<Void> deletePickupBlackout(@PathVariable long id, @PathVariable long blackoutId) {
        pickupSlotConfigService.deleteBlackout(id, blackoutId);
        return ApiResponse.ok();
    }
}
