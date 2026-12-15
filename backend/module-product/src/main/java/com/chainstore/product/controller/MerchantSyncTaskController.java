package com.chainstore.product.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageResult;
import com.chainstore.product.dto.SyncTaskDetailRspDTO;
import com.chainstore.product.dto.SyncTaskIdRspDTO;
import com.chainstore.product.dto.SyncTaskPageReqDTO;
import com.chainstore.product.dto.SyncTaskRspDTO;
import com.chainstore.product.service.ProductSyncService;
import com.chainstore.product.service.SyncTaskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "商品同步任务", description = "下发、更新同步、强制覆盖的执行结果与重试。老板和管理员可用")
@RestController
@RequestMapping("/api/merchant/v1/sync-tasks")
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
public class MerchantSyncTaskController {

    private final SyncTaskService tasks;
    private final ProductSyncService sync;

    public MerchantSyncTaskController(SyncTaskService tasks, ProductSyncService sync) {
        this.tasks = tasks;
        this.sync = sync;
    }

    @Operation(summary = "同步任务列表", description = "最新的在前")
    @GetMapping
    public ApiResponse<PageResult<SyncTaskRspDTO>> page(@ParameterObject SyncTaskPageReqDTO req) {
        return ApiResponse.ok(tasks.page(req));
    }

    @Operation(summary = "同步任务详情", description = "含每个商品在每家门店的结果与失败原因")
    @GetMapping("/{id}")
    public ApiResponse<SyncTaskDetailRspDTO> get(@PathVariable long id) {
        return ApiResponse.ok(tasks.get(id));
    }

    @Operation(summary = "重试失败的门店", description = "只重新投递失败的组合；没有失败的直接返回")
    @PostMapping("/{id}/retry")
    public ApiResponse<SyncTaskIdRspDTO> retry(@PathVariable long id) {
        return ApiResponse.ok(sync.retry(id));
    }
}
