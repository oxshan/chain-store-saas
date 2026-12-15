package com.chainstore.member.internal.controller;

import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageQuery;
import com.chainstore.common.web.PageResult;
import com.chainstore.member.internal.dto.AdjustRequest;
import com.chainstore.member.internal.dto.LedgerView;
import com.chainstore.member.internal.dto.MemberQuery;
import com.chainstore.member.internal.dto.MemberView;
import com.chainstore.member.internal.service.MemberQueryService;
import com.chainstore.member.internal.service.PointsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "会员与积分", description = "会员属于商户、跨门店通用。老板、管理员可调整积分；店长只读（PRD 4.1）")
@RestController
@RequestMapping("/api/merchant/v1/members")
@PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'STORE_MANAGER')")
public class MemberAdminController {

    private final MemberQueryService queries;
    private final PointsService points;

    public MemberAdminController(MemberQueryService queries, PointsService points) {
        this.queries = queries;
        this.points = points;
    }

    @Operation(summary = "会员列表",
            description = "phone：完整手机号或后四位；joinedFrom / joinedTo：入会日期（含）。sort 白名单：joinedAt、pointsBalance、totalPaidAmount、id；默认按入会时间倒序")
    @GetMapping
    public ApiResponse<PageResult<MemberView>> page(@ParameterObject MemberQuery query) {
        return ApiResponse.ok(queries.page(query));
    }

    @Operation(summary = "会员详情")
    @GetMapping("/{id}")
    public ApiResponse<MemberView> get(@PathVariable long id) {
        return ApiResponse.ok(queries.get(id));
    }

    @Operation(summary = "积分流水", description = "sort 白名单：createdAt、id；默认按时间倒序")
    @GetMapping("/{id}/points-ledger")
    public ApiResponse<PageResult<LedgerView>> ledger(@PathVariable long id, @ParameterObject PageQuery query) {
        return ApiResponse.ok(queries.ledger(id, query));
    }

    @Operation(summary = "手动调整积分",
            description = "仅老板、管理员。points 可正可负，扣减不能超过余额（192001）；remark 必填。写积分流水（ADJUST）和审计日志。需要 Idempotency-Key")
    @PostMapping("/{id}/points-adjust")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Idempotent
    public ApiResponse<LedgerView> adjust(@PathVariable long id, @Valid @RequestBody AdjustRequest request) {
        return ApiResponse.ok(queries.ledgerEntry(points.adjust(id, request.points(), request.remark().trim()).ledgerId()));
    }
}
