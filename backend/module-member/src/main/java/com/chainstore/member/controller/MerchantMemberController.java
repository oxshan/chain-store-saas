package com.chainstore.member.controller;

import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageQuery;
import com.chainstore.common.web.PageResult;
import com.chainstore.member.dto.MemberPageReqDTO;
import com.chainstore.member.dto.MemberRspDTO;
import com.chainstore.member.dto.PointsAdjustReqDTO;
import com.chainstore.member.dto.PointsLedgerRspDTO;
import com.chainstore.member.service.MemberService;
import com.chainstore.member.service.PointsService;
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
public class MerchantMemberController {

    private final MemberService memberService;
    private final PointsService pointsService;

    public MerchantMemberController(MemberService memberService, PointsService pointsService) {
        this.memberService = memberService;
        this.pointsService = pointsService;
    }

    @Operation(summary = "会员列表",
            description = "phone：完整手机号或后四位；joinedFrom / joinedTo：入会日期（含）。sort 白名单：joinedAt、pointsBalance、totalPaidAmount、id；默认按入会时间倒序")
    @GetMapping
    public ApiResponse<PageResult<MemberRspDTO>> page(@ParameterObject MemberPageReqDTO query) {
        return ApiResponse.ok(memberService.page(query));
    }

    @Operation(summary = "会员详情")
    @GetMapping("/{id}")
    public ApiResponse<MemberRspDTO> get(@PathVariable long id) {
        return ApiResponse.ok(memberService.get(id));
    }

    @Operation(summary = "积分流水", description = "sort 白名单：createdAt、id；默认按时间倒序")
    @GetMapping("/{id}/points-ledger")
    public ApiResponse<PageResult<PointsLedgerRspDTO>> ledger(@PathVariable long id, @ParameterObject PageQuery query) {
        return ApiResponse.ok(memberService.ledger(id, query));
    }

    @Operation(summary = "手动调整积分",
            description = "仅老板、管理员。points 可正可负，扣减不能超过余额（192001）；remark 必填。写积分流水（ADJUST）和审计日志。需要 Idempotency-Key")
    @PostMapping("/{id}/points-adjust")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Idempotent
    public ApiResponse<PointsLedgerRspDTO> adjust(@PathVariable long id, @Valid @RequestBody PointsAdjustReqDTO request) {
        return ApiResponse.ok(pointsService.adjust(id, request.getPoints(), request.getRemark().trim()));
    }
}
