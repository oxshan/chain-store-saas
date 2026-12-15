package com.chainstore.marketing.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "C 端生效中的满减活动摘要")
public class MallFullReductionRspDTO {

    private Long id;
    private String name;
    private List<FullReductionTierDTO> tiers;
    private String storeScope;
    private String productScope;
    private LocalDateTime startAt;
    private LocalDateTime endAt;
}
