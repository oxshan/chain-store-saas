package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class ItemSnapshotTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ItemSnapshotOption CANDLES = new ItemSnapshotOption(23L, "蜡烛", "SELECT", "两支");
    private static final ItemSnapshotOption CARD = new ItemSnapshotOption(11L, "生日牌", "TEXT", " 生日快乐 🎂 ");

    private static ItemSnapshot.ItemSnapshotBuilder resolvedItem() {
        return ItemSnapshot.builder()
                .title("海盐橘子蛋糕").imageKey("cake.png")
                .specText("6寸 / 橘子").spec(Map.of("尺寸", "6寸", "口味", "橘子"))
                .options(List.of(CANDLES, CARD))
                .originalPrice(15_900L).price(12_900L)
                .sevenDayReturn(false).presaleLeadMinutes(240)
                .detail(JSON.createObjectNode());
    }

    @Test
    void canonicalizesObjectKeysRecursivelyAndKeepsServerDisplayOrderAndText() {
        LinkedHashMap<String, String> spec = new LinkedHashMap<>();
        spec.put("尺寸", "6寸");
        spec.put("口味", "橘子");
        ObjectNode detail = JSON.createObjectNode();
        detail.put("weight", 500);
        detail.putArray("images").addObject().put("url", "cake.png").putNull("caption");
        ObjectNode reordered = JSON.createObjectNode();
        reordered.putArray("images").addObject().putNull("caption").put("url", "cake.png");
        reordered.put("weight", 500);

        ItemSnapshot first = resolvedItem().spec(spec).detail(detail).build();
        ItemSnapshot second = resolvedItem().spec(spec.reversed()).detail(reordered).build();

        assertThat(first).isEqualTo(second);
        assertThat(first.getMd5()).matches("[0-9a-f]{32}").isEqualTo(second.getMd5());
        assertThat(first.getSpecText()).isEqualTo("6寸 / 橘子");
        assertThat(first.getSpecJson()).isEqualTo("{\"口味\":\"橘子\",\"尺寸\":\"6寸\"}");
        assertThat(first.getOptionsJson()).isEqualTo("""
                [{"name":"蜡烛","optionId":23,"type":"SELECT","value":"两支"},\
                {"name":"生日牌","optionId":11,"type":"TEXT","value":" 生日快乐 🎂 "}]""");
        assertThat(first.getDetail()).isEqualTo("""
                {"images":[{"caption":null,"url":"cake.png"}],"weight":500}""");
    }

    @Test
    void preservesDifferencesInEverySnapshotColumn() {
        String original = resolvedItem().build().getMd5();
        assertThat(resolvedItem().title("橘子蛋糕").build().getMd5()).isNotEqualTo(original);
        assertThat(resolvedItem().imageKey("").build().getMd5()).isNotEqualTo(original);
        assertThat(resolvedItem().specText("橘子 / 6寸").build().getMd5()).isNotEqualTo(original);
        assertThat(resolvedItem().spec(Map.of("大小", "6寸", "口味", "橘子")).build().getMd5()).isNotEqualTo(original);
        assertThat(resolvedItem().options(List.of(CARD, CANDLES)).build().getMd5()).isNotEqualTo(original);
        assertThat(resolvedItem().originalPrice(0L).build().getMd5()).isNotEqualTo(original);
        assertThat(resolvedItem().price(12_901L).build().getMd5()).isNotEqualTo(original);
        assertThat(resolvedItem().sevenDayReturn(true).build().getMd5()).isNotEqualTo(original);
        assertThat(resolvedItem().presaleLeadMinutes(0).build().getMd5()).isNotEqualTo(original);
        assertThat(resolvedItem().detail(JSON.createObjectNode().put("weight", 500)).build().getMd5())
                .isNotEqualTo(original);
    }

    @Test
    void preservesOptionIdentityNameTypeAndExactCustomerText() {
        String original = resolvedItem().build().getMd5();
        for (ItemSnapshotOption changed : List.of(
                new ItemSnapshotOption(12L, CARD.name(), CARD.type(), CARD.value()),
                new ItemSnapshotOption(CARD.optionId(), "祝福语", CARD.type(), CARD.value()),
                new ItemSnapshotOption(CARD.optionId(), CARD.name(), "SELECT", CARD.value()),
                new ItemSnapshotOption(CARD.optionId(), CARD.name(), CARD.type(), CARD.value().strip()))) {
            assertThat(resolvedItem().options(List.of(CANDLES, changed)).build().getMd5())
                    .as("加购项 %s", changed).isNotEqualTo(original);
        }
    }

    @Test
    void distinguishesArrayOrderAndNestedNullFromMissingOrLiteralNull() {
        ObjectNode detail = JSON.createObjectNode();
        detail.putArray("images").add("front").add("side");
        ObjectNode reversed = JSON.createObjectNode();
        reversed.putArray("images").add("side").add("front");
        assertThat(resolvedItem().detail(detail).build().getMd5())
                .isNotEqualTo(resolvedItem().detail(reversed).build().getMd5());

        ObjectNode shipping = detail.putObject("shipping");
        String missing = resolvedItem().detail(detail).build().getMd5();
        shipping.putNull("freightTemplateId");
        String explicitNull = resolvedItem().detail(detail).build().getMd5();
        shipping.put("freightTemplateId", "null");
        String literal = resolvedItem().detail(detail).build().getMd5();
        assertThat(List.of(missing, explicitNull, literal)).doesNotHaveDuplicates();
    }

    @Test
    void encodesFieldBoundariesEvenWhenValuesContainDelimiters() {
        ItemSnapshot first = resolvedItem().title("a|b").imageKey("c").build();
        ItemSnapshot second = resolvedItem().title("a").imageKey("b|c").build();
        assertThat(first.getMd5()).isNotEqualTo(second.getMd5());
        assertThat(resolvedItem().title("ab").imageKey("c").build().getMd5())
                .isNotEqualTo(resolvedItem().title("a").imageKey("bc").build().getMd5());
        assertThat(resolvedItem().originalPrice(123L).price(4L).build().getMd5())
                .isNotEqualTo(resolvedItem().originalPrice(12L).price(34L).build().getMd5());
    }

    @Test
    void hashesEmptyImageNoDimensionsNoOptionsAndNoExtrasAsFixedUtf8Json() {
        ItemSnapshot item = resolvedItem().title("蛋糕").imageKey("").specText("").spec(Map.of())
                .options(List.of()).originalPrice(0L).price(1L).presaleLeadMinutes(0).build();
        assertThat(item.getImageKey()).isEmpty();
        assertThat(item.getSpecJson()).isEqualTo("{}");
        assertThat(item.getOptionsJson()).isEqualTo("[]");
        assertThat(item.getDetail()).isEqualTo("{}");
        assertThat(item.getMd5()).isEqualTo("cdec201c7050414209401d1b94eaaedf");
    }

    @Test
    void rejectsUnknownOrMissingDimensionsInsteadOfInferringFromDisplayText() {
        assertThatIllegalArgumentException().isThrownBy(() -> resolvedItem().spec(null).build());
        assertThatIllegalArgumentException().isThrownBy(() -> resolvedItem().specText("").spec(null).build());
        assertThatIllegalArgumentException().isThrownBy(() -> resolvedItem().spec(Map.of()).build());
        assertThatIllegalArgumentException().isThrownBy(() -> resolvedItem().specText("").build());
        assertThatIllegalArgumentException().isThrownBy(() -> resolvedItem().spec(Map.of("", "6寸")).build());
        assertThatIllegalArgumentException().isThrownBy(() -> resolvedItem().spec(Map.of("尺寸", " ")).build());
    }

    @Test
    void rejectsMissingRequiredFieldsInsteadOfAssumingDefaults() {
        assertThatNullPointerException().isThrownBy(() -> resolvedItem().title(null).build());
        assertThatNullPointerException().isThrownBy(() -> resolvedItem().imageKey(null).build());
        assertThatNullPointerException().isThrownBy(() -> resolvedItem().specText(null).build());
        assertThatNullPointerException().isThrownBy(() -> resolvedItem().options(null).build());
        assertThatNullPointerException().isThrownBy(() -> resolvedItem().originalPrice(null).build());
        assertThatNullPointerException().isThrownBy(() -> resolvedItem().price(null).build());
        assertThatNullPointerException().isThrownBy(() -> resolvedItem().sevenDayReturn(null).build());
        assertThatNullPointerException().isThrownBy(() -> resolvedItem().presaleLeadMinutes(null).build());
        assertThatNullPointerException().isThrownBy(() -> resolvedItem().detail(null).build());
    }

    @Test
    void freezesCallerOwnedCollectionsBeforeReturning() {
        Map<String, String> spec = new LinkedHashMap<>(Map.of("尺寸", "6寸", "口味", "橘子"));
        List<ItemSnapshotOption> options = new ArrayList<>(List.of(CANDLES, CARD));
        ObjectNode detail = JSON.createObjectNode();
        ItemSnapshot item = resolvedItem().spec(spec).options(options).detail(detail).build();
        spec.clear();
        options.clear();
        detail.put("weight", 500);
        assertThat(item).isEqualTo(resolvedItem().build());
    }
}
