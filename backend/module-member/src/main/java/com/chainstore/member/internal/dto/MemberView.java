package com.chainstore.member.internal.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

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
