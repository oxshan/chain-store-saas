package com.chainstore.member.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.Data;

@Data
@Schema(description = "C 端：我在当前店铺的会员信息")
public class MallMemberRspDTO {

    private Long id;
    private Integer pointsBalance;
    @Schema(description = "累计实付（分）")
    private Long totalPaidAmount;
    private Integer orderCount;
    private LocalDateTime joinedAt;
}
