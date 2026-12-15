package com.chainstore.mall.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.product.api.dto.FulfillmentType;
import org.junit.jupiter.api.Test;

class FulfillmentHintFormatterTest {

    @Test
    void formatsFulfillmentLabelsAccordingToMerchantSwitches() {
        assertThat(FulfillmentHintFormatter.fulfillmentLabels(FulfillmentType.BOTH, true, true))
                .containsExactly("快递", "自提");
        assertThat(FulfillmentHintFormatter.fulfillmentLabels(FulfillmentType.BOTH, true, false))
                .containsExactly("仅快递");
        assertThat(FulfillmentHintFormatter.fulfillmentLabels(FulfillmentType.PICKUP_ONLY, true, true))
                .containsExactly("仅自提");
        assertThat(FulfillmentHintFormatter.fulfillmentLabels(FulfillmentType.EXPRESS_ONLY, true, true))
                .containsExactly("仅快递");
    }

    @Test
    void formatsPresaleHints() {
        assertThat(FulfillmentHintFormatter.presaleHint(FulfillmentType.BOTH, 0)).isNull();
        assertThat(FulfillmentHintFormatter.presaleHint(FulfillmentType.BOTH, null)).isNull();
        assertThat(FulfillmentHintFormatter.presaleHint(FulfillmentType.BOTH, 240)).isEqualTo("需提前 4 小时预订");
        assertThat(FulfillmentHintFormatter.presaleHint(FulfillmentType.PICKUP_ONLY, 90))
                .isEqualTo("需提前 1 小时 30 分钟预订（仅到店自提）");
        assertThat(FulfillmentHintFormatter.presaleHint(FulfillmentType.EXPRESS_ONLY, 2880))
                .isEqualTo("预计 2 天后发货");
    }
}
