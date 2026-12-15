package com.chainstore.member.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.Data;

@Data
@Schema(description = "会员")
public class MemberRspDTO {

    private Long id;
    private Long customerId;
    @Schema(description = "顾客昵称，可为 null")
    private String nickname;
    @Schema(description = "脱敏手机号", example = "138****8821")
    private String phone;
    private Integer pointsBalance;
    @Schema(description = "累计实付（分）")
    private Long totalPaidAmount;
    private Integer orderCount;
    private LocalDateTime joinedAt;
    private LocalDateTime lastOrderAt;
}
