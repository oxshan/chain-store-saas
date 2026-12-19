package com.chainstore.platform.dto;

import com.chainstore.platform.enums.EnableStatus;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 套餐响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlanRspDTO {

    private Long id;
    private String name;
    private Integer maxStores;
    private Integer maxProducts;
    private EnableStatus status;
    /** 正在使用该套餐的商户数。 */
    private Integer merchantCount;
    private LocalDateTime createdAt;
}
