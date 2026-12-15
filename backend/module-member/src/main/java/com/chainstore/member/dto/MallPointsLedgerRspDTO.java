package com.chainstore.member.dto;

import com.chainstore.member.api.PointsBizType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.Data;

@Data
@Schema(description = "C 端积分明细")
public class MallPointsLedgerRspDTO {

    private Long id;
    private Integer changePoints;
    private Integer balanceAfter;
    private PointsBizType bizType;
    @Schema(description = "备注；只有商户手动调整时返回")
    private String remark;
    private LocalDateTime createdAt;
}
