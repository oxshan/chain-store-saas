package com.chainstore.member.dto;

import com.chainstore.member.api.PointsBizType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.Data;

@Data
@Schema(description = "积分流水")
public class PointsLedgerRspDTO {

    private Long id;
    private Long memberId;
    @Schema(description = "变动积分，增加为正、减少为负")
    private Integer changePoints;
    private Integer balanceAfter;
    private PointsBizType bizType;
    private String bizNo;
    private String remark;
    @Schema(description = "操作员工 ID；系统记账为 null")
    private Long operatorId;
    private LocalDateTime createdAt;
}
