package com.chainstore.product.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.product.convert.SyncConvert;
import com.chainstore.product.enums.BranchField;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BranchCopyWriterTest {

    @Test
    void policyKeyMapsSkuPriceToPrice() {
        assertThat(BranchField.skuPriceKey(101L)).isEqualTo("sku:101:price");
        assertThat(BranchField.policyKeyOf("sku:101:price")).isEqualTo("price");
        assertThat(BranchField.policyKeyOf("title")).isEqualTo("title");
        assertThat(BranchField.of("price")).contains(BranchField.PRICE);
        assertThat(BranchField.of("unknown")).isEmpty();
    }

    @Test
    void withoutForcedRemovesWildcardOrMatchingPolicyField() {
        Set<String> overridden = new LinkedHashSet<>(List.of("title", "sku:101:price", "sku:102:price", "status"));

        assertThat(BranchCopyWriter.withoutForced(overridden, null)).containsExactly("title", "sku:101:price", "sku:102:price", "status");
        assertThat(BranchCopyWriter.withoutForced(overridden, List.of("*"))).isEmpty();
        assertThat(BranchCopyWriter.withoutForced(overridden, List.of("price"))).containsExactly("title", "status");
        assertThat(BranchCopyWriter.withoutForced(overridden, List.of("title"))).containsExactly("sku:101:price", "sku:102:price", "status");
    }

    @Test
    void overriddenPolicyFieldsDeduplicatesSkuPrices() {
        assertThat(SyncConvert.overriddenPolicyFields(List.of("sku:1:price", "sku:2:price", "title", "status")))
                .containsExactly("price", "title", "status");
    }
}
