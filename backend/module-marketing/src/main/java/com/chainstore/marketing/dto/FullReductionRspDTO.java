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
@Schema(description = "满减活动响应")
public class FullReductionRspDTO {

    private Long id;
    private String name;
    private List<FullReductionTierDTO> tiers;
    private String storeScope;
    private List<Long> storeIds;
    private String productScope;
    private List<Long> productIds;
    private LocalDateTime startAt;
    private LocalDateTime endAt;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
