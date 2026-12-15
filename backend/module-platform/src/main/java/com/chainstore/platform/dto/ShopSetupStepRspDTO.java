package com.chainstore.platform.dto;

import com.chainstore.platform.enums.ShopSetupStepCode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 开店初始化引导单个步骤的进度。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ShopSetupStepRspDTO {

    private ShopSetupStepCode code;
    private String title;
    private String description;
    /** 当前商户是否适用该步骤（如单店不适用库存模式选择；未开快递不适用运费模板）。 */
    private boolean applicable;
    /** 是否为正式对外营业的必需步骤。 */
    private boolean required;
    private boolean completed;
    /** 当前步骤的简短状态摘要。 */
    private String summary;
}
