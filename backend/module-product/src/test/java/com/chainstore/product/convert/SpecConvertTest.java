package com.chainstore.product.convert;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.product.dto.MallSpecGroupRspDTO;
import com.chainstore.product.enums.OwnerType;
import com.chainstore.product.enums.SkuStatus;
import com.chainstore.product.model.Sku;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.Test;

class SpecConvertTest {

    private static Sku sku(String json, String text, SkuStatus status) {
        Sku sku = new Sku();
        sku.setOwnerType(OwnerType.HQ);
        sku.setSpecJson(json);
        sku.setSpecText(text);
        sku.setStatus(status);
        return sku;
    }

    @Test
    void restoresKeyOrderFromSpecText() {
        // MySQL 返回时键被重排成「口味」在前
        LinkedHashMap<String, String> spec = SpecConvert.ordered("{\"口味\":\"海盐\",\"尺寸\":\"6寸\"}", "6寸 / 海盐");
        assertThat(spec.keySet()).containsExactly("尺寸", "口味");
        assertThat(spec.values()).containsExactly("6寸", "海盐");
    }

    @Test
    void sameValueInTwoDimensionsIsStillComplete() {
        LinkedHashMap<String, String> spec = SpecConvert.ordered("{\"a\":\"1\",\"b\":\"1\"}", "1 / 1");
        assertThat(spec).hasSize(2);
    }

    @Test
    void singleSpecIsEmpty() {
        assertThat(SpecConvert.ordered("{}", "")).isEmpty();
        assertThat(SpecConvert.text(new LinkedHashMap<>())).isEmpty();
        assertThat(SpecConvert.groups(List.of(sku("{}", "", SkuStatus.ACTIVE)))).isEmpty();
    }

    @Test
    void groupsAndSummaryFollowSkuOrder() {
        List<Sku> skus = List.of(
                sku("{\"尺寸\":\"6寸\",\"口味\":\"海盐\"}", "6寸 / 海盐", SkuStatus.ACTIVE),
                sku("{\"尺寸\":\"6寸\",\"口味\":\"红茶\"}", "6寸 / 红茶", SkuStatus.ACTIVE),
                sku("{\"尺寸\":\"8寸\",\"口味\":\"海盐\"}", "8寸 / 海盐", SkuStatus.DISABLED));
        List<MallSpecGroupRspDTO> groups = SpecConvert.groups(skus);
        assertThat(groups).extracting(MallSpecGroupRspDTO::getName).containsExactly("尺寸", "口味");
        assertThat(groups.get(0).getValues()).containsExactly("6寸", "8寸");
        assertThat(SpecConvert.summary(skus)).isEqualTo("尺寸 1 · 口味 2");
    }
}
