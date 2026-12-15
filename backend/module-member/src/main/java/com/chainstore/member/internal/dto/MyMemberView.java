package com.chainstore.member.internal.dto;

import com.chainstore.member.internal.entity.Member;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;

@Schema(description = "C 端：我在当前店铺的会员信息")
public record MyMemberView(
        Long id,
        Integer pointsBalance,
        @Schema(description = "累计实付（分）") Long totalPaidAmount,
        Integer orderCount,
        LocalDateTime joinedAt) {

    public static MyMemberView of(Member m) {
        return new MyMemberView(m.getId(), m.getPointsBalance(), m.getTotalPaidAmount(), m.getOrderCount(), m.getJoinedAt());
    }
}
