package com.chainstore.member.internal;

import com.chainstore.common.web.PageQuery;
import com.chainstore.member.api.PointsBizType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.format.annotation.DateTimeFormat;

public final class MemberDtos {

    private MemberDtos() {
    }

    /** 会员列表筛选。 */
    public static class MemberQuery extends PageQuery {

        @Schema(description = "完整手机号（11 位）或手机号后四位", example = "8821")
        private String phone;

        @Schema(description = "入会日期起（含），yyyy-MM-dd", example = "2026-12-01")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate joinedFrom;

        @Schema(description = "入会日期止（含），yyyy-MM-dd", example = "2026-12-31")
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
        private LocalDate joinedTo;

        public String getPhone() {
            return phone;
        }

        public void setPhone(String phone) {
            this.phone = phone == null || phone.isBlank() ? null : phone.trim();
        }

        public LocalDate getJoinedFrom() {
            return joinedFrom;
        }

        public void setJoinedFrom(LocalDate joinedFrom) {
            this.joinedFrom = joinedFrom;
        }

        public LocalDate getJoinedTo() {
            return joinedTo;
        }

        public void setJoinedTo(LocalDate joinedTo) {
            this.joinedTo = joinedTo;
        }
    }

    @Schema(description = "会员")
    public record MemberView(
            Long id,
            Long customerId,
            @Schema(description = "顾客昵称，可为 null") String nickname,
            @Schema(description = "脱敏手机号", example = "138****8821") String phone,
            Integer pointsBalance,
            @Schema(description = "累计实付（分）") Long totalPaidAmount,
            Integer orderCount,
            LocalDateTime joinedAt,
            LocalDateTime lastOrderAt) {
    }

    @Schema(description = "积分流水")
    public record LedgerView(
            Long id,
            Long memberId,
            @Schema(description = "变动积分，增加为正、减少为负") Integer changePoints,
            Integer balanceAfter,
            PointsBizType bizType,
            String bizNo,
            String remark,
            @Schema(description = "操作员工 ID；系统记账为 null") Long operatorId,
            LocalDateTime createdAt) {

        static LedgerView of(PointsLedger l) {
            return new LedgerView(l.getId(), l.getMemberId(), l.getChangePoints(), l.getBalanceAfter(), l.getBizType(),
                    l.getBizNo(), l.getRemark(), l.getOperatorId(), l.getCreatedAt());
        }
    }

    @Schema(description = "手动调整积分")
    public record AdjustRequest(
            @Schema(description = "调整的积分，正数增加、负数扣减", example = "200")
            @NotNull(message = "请输入调整的积分")
            @Min(value = -1_000_000, message = "单次最多扣减 1000000 积分")
            @Max(value = 1_000_000, message = "单次最多增加 1000000 积分") Integer points,
            @Schema(description = "调整原因", example = "老客生日月关怀赠送")
            @NotBlank(message = "请填写调整原因")
            @Size(max = 200, message = "调整原因不超过 200 个字") String remark) {
    }

    @Schema(description = "C 端：我在当前店铺的会员信息")
    public record MyMemberView(
            Long id,
            Integer pointsBalance,
            @Schema(description = "累计实付（分）") Long totalPaidAmount,
            Integer orderCount,
            LocalDateTime joinedAt) {

        static MyMemberView of(Member m) {
            return new MyMemberView(m.getId(), m.getPointsBalance(), m.getTotalPaidAmount(), m.getOrderCount(),
                    m.getJoinedAt());
        }
    }

    @Schema(description = "C 端积分明细")
    public record MyLedgerView(
            Long id,
            Integer changePoints,
            Integer balanceAfter,
            PointsBizType bizType,
            String remark,
            LocalDateTime createdAt) {

        static MyLedgerView of(PointsLedger l) {
            return new MyLedgerView(l.getId(), l.getChangePoints(), l.getBalanceAfter(), l.getBizType(),
                    l.getBizType() == PointsBizType.ADJUST ? l.getRemark() : null, l.getCreatedAt());
        }
    }

    /** C 端积分明细的游标：按 id 倒序翻页。 */
    record LedgerCursor(Long id) {
    }
}
