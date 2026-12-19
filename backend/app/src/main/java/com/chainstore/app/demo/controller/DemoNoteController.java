package com.chainstore.app.demo.controller;

import com.chainstore.app.demo.dto.DemoNoteCreateReqDTO;
import com.chainstore.app.demo.dto.DemoNotePageReqDTO;
import com.chainstore.app.demo.dto.DemoNoteRspDTO;
import com.chainstore.app.demo.service.DemoNoteService;
import com.chainstore.common.id.OrderNoGenerator;
import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.common.web.CursorQuery;
import com.chainstore.common.web.PageResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "示例", description = "演示统一响应、分页、错误码、幂等、商户隔离")
@RestController
@RequestMapping("/api/merchant/v1/demo-notes")
public class DemoNoteController {

    private final DemoNoteService service;
    private final OrderNoGenerator orderNoGenerator;

    public DemoNoteController(DemoNoteService service, OrderNoGenerator orderNoGenerator) {
        this.service = service;
        this.orderNoGenerator = orderNoGenerator;
    }

    @Operation(summary = "页码分页列表", description = "sort 白名单：createdAt、priceAmount、id")
    @GetMapping
    public ApiResponse<PageResult<DemoNoteRspDTO>> page(@ParameterObject DemoNotePageReqDTO query) {
        return ApiResponse.ok(service.page(query));
    }

    @Operation(summary = "游标分页列表")
    @GetMapping("/feed")
    public ApiResponse<CursorPageResult<DemoNoteRspDTO>> feed(@ParameterObject CursorQuery query) {
        return ApiResponse.ok(service.feed(query));
    }

    @Operation(summary = "详情")
    @GetMapping("/{id}")
    public ApiResponse<DemoNoteRspDTO> get(@PathVariable long id) {
        return ApiResponse.ok(service.get(id));
    }

    @Operation(summary = "新建（幂等：必须带 Idempotency-Key）")
    @Idempotent
    @PostMapping
    public ApiResponse<DemoNoteRspDTO> create(@Valid @RequestBody DemoNoteCreateReqDTO request) {
        return ApiResponse.ok(service.create(request));
    }

    @Operation(summary = "删除")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable long id) {
        service.delete(id);
        return ApiResponse.ok();
    }

    @Operation(summary = "生成一个 18 位订单号（演示）")
    @PostMapping("/order-no")
    public ApiResponse<String> orderNo() {
        return ApiResponse.ok(orderNoGenerator.next());
    }
}
