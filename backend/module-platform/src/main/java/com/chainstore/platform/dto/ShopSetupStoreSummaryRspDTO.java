package com.chainstore.platform.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 开店引导中展示的首个门店摘要。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShopSetupStoreSummaryRspDTO {

    private Long id;
    private String name;
    private String phone;
    private String address;
    private boolean profileCompleted;
}
