package com.chainstore.order.service.impl;

import static com.chainstore.order.service.impl.CheckoutItemSnapshotConvert.toSnapshot;
import static com.chainstore.product.api.dto.OptionType.SELECT;
import static com.chainstore.product.api.dto.OptionType.TEXT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.CartOptionBO;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.convert.CartOptionConvert;
import com.chainstore.order.dto.CartOptionReqDTO;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.product.api.dto.ProductOption;
import com.chainstore.product.api.dto.SellableSku;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CheckoutItemSnapshotConvertTest {

    private final SellableSku sku = SellableSku.builder()
            .hqProductId(10L).productId(10L).hqSkuId(11L).skuId(11L)
            .title("海盐蛋糕").imageKey("cake.png").specText("6寸 / 海盐")
            .spec(Map.of("口味", "海盐", "尺寸", "6寸"))
            .originalPrice(15_900L).price(12_900L).sevenDayReturn(false).presaleLeadMinutes(240)
            .onSale(true).build();

    private final ProductOption card = new ProductOption(12L, "生日牌", TEXT, true, List.of());

    @Test
    void sharedSkuKeepsUnitPricesAndServerSpecRegardlessOfQuantity() {
        sku.setOptions(List.of(card));
        var choices = List.of(new CartOptionBO("生日牌", TEXT, 0, " 生日快乐 🎂 "));
        ItemSnapshot snapshot = toSnapshot(new CheckoutItemBO(null, sku, 3, choices));

        assertThat(snapshot.getTitle()).isEqualTo("海盐蛋糕");
        assertThat(snapshot.getImageKey()).isEqualTo("cake.png");
        assertThat(snapshot.getSpecText()).isEqualTo("6寸 / 海盐");
        assertThat(snapshot.getSpecJson()).isEqualTo("{\"口味\":\"海盐\",\"尺寸\":\"6寸\"}");
        assertThat(snapshot.getOriginalPrice()).isEqualTo(15_900L);
        assertThat(snapshot.getPrice()).isEqualTo(12_900L);
        assertThat(snapshot.isSevenDayReturn()).isFalse();
        assertThat(snapshot.getPresaleLeadMinutes()).isEqualTo(240);
        assertThat(snapshot.getDetail()).isEqualTo("{}");
        assertThat(snapshot.getOptionsJson()).isEqualTo("""
                [{"name":"生日牌","optionId":12,"type":"TEXT","value":" 生日快乐 🎂 "}]""");
        assertThat(snapshot).isEqualTo(toSnapshot(new CheckoutItemBO(99L, sku, 1, choices)));
    }

    @Test
    void resolvesNewCopyIdsInDefinitionOrderCountingSkippedOptionsWithinEachNameAndType() {
        var source = List.of(new ProductOption(21L, "生日牌", TEXT, false, List.of()),
                new ProductOption(22L, "生日牌", SELECT, true, List.of("红色", "蓝色")),
                new ProductOption(23L, "生日牌", TEXT, true, List.of()),
                new ProductOption(24L, "生日牌", TEXT, false, List.of()));
        var choices = CartOptionConvert.normalizeOptions(source,
                List.of(choice(24, "第二行"), choice(22, "蓝色"), choice(23, "第一行")));
        sku.setProductId(30L);
        sku.setSkuId(31L);
        sku.setTitle("分店海盐蛋糕");
        sku.setPrice(10_000L);
        sku.setOptions(List.of(new ProductOption(34L, "生日牌", TEXT, false, List.of()),
                new ProductOption(33L, "生日牌", TEXT, true, List.of()),
                new ProductOption(32L, "生日牌", SELECT, true, List.of("蓝色")),
                new ProductOption(35L, "生日牌", TEXT, false, List.of())));

        ItemSnapshot snapshot = toSnapshot(new CheckoutItemBO(100L, sku, 2, choices));
        assertThat(snapshot.getTitle()).isEqualTo("分店海盐蛋糕");
        assertThat(snapshot.getPrice()).isEqualTo(10_000L);
        assertThat(snapshot.getOptionsJson()).isEqualTo("""
                [{"name":"生日牌","optionId":33,"type":"TEXT","value":"第一行"},\
                {"name":"生日牌","optionId":32,"type":"SELECT","value":"蓝色"},\
                {"name":"生日牌","optionId":35,"type":"TEXT","value":"第二行"}]""");
        assertThat(toSnapshot(new CheckoutItemBO(100L, sku, 2, choices.reversed()))).isEqualTo(snapshot);
    }

    @Test
    void rejectsMissingRequiredDuplicateOrUnmatchedChoicesAndInvalidValues() {
        sku.setOptions(List.of(card, new ProductOption(13L, "蜡烛", SELECT, false, List.of("两支"))));
        var valid = new CartOptionBO("生日牌", TEXT, 0, "祝福");
        assertThat(toSnapshot(new CheckoutItemBO(null, sku, 1, List.of(valid))).getOptionsJson())
                .isEqualTo("""
                        [{"name":"生日牌","optionId":12,"type":"TEXT","value":"祝福"}]""");
        for (var choices : List.of(List.<CartOptionBO>of(), List.of(valid, valid),
                List.of(valid, new CartOptionBO("生日牌", TEXT, 0, "另一行")),
                List.of(valid, new CartOptionBO("蜡烛", SELECT, 0, "一支")),
                List.of(valid, new CartOptionBO("蜡烛", TEXT, 0, "两支")),
                List.of(valid, new CartOptionBO("未知", TEXT, 0, "祝福")),
                List.of(valid, new CartOptionBO("生日牌", TEXT, 1, "祝福")),
                List.of(new CartOptionBO("生日牌", TEXT, -1, "祝福")),
                List.of(new CartOptionBO("生日牌", TEXT, 0, " ")))) {
            assertThatThrownBy(() -> toSnapshot(new CheckoutItemBO(null, sku, 1, choices)))
                    .as("加购项 %s", choices).isInstanceOfSatisfying(BizException.class,
                            error -> assertThat(error.errorCode()).isEqualTo(OrderErrorCode.PRODUCT_UNAVAILABLE));
        }
    }

    @Test
    void rejectsDuplicateActualOptionIds() {
        sku.setOptions(List.of(card, new ProductOption(12L, "留言", TEXT, false, List.of())));
        var choices = List.of(new CartOptionBO("生日牌", TEXT, 0, "祝福"), new CartOptionBO("留言", TEXT, 0, "谢谢"));
        assertThatThrownBy(() -> toSnapshot(new CheckoutItemBO(null, sku, 1, choices)))
                .isInstanceOfSatisfying(BizException.class,
                        error -> assertThat(error.errorCode()).isEqualTo(OrderErrorCode.PRODUCT_UNAVAILABLE));
    }

    @Test
    void requiresStructuredSpecEvenWhenDisplayTextLooksParseable() {
        sku.setSpec(null);
        CheckoutItemBO item = new CheckoutItemBO(null, sku, 1, List.of());
        assertThatThrownBy(() -> toSnapshot(item)).isInstanceOfSatisfying(BizException.class,
                error -> assertThat(error.errorCode()).isEqualTo(ProductErrorCode.PRODUCT_UNAVAILABLE));

        sku.setSpecText("");
        sku.setSpec(Map.of());
        ItemSnapshot snapshot = toSnapshot(item);
        assertThat(snapshot.getSpecText()).isEmpty();
        assertThat(snapshot.getSpecJson()).isEqualTo("{}");
        assertThat(snapshot.getOptionsJson()).isEqualTo("[]");
    }

    private CartOptionReqDTO choice(long id, String value) {
        var choice = new CartOptionReqDTO();
        choice.setOptionId(id);
        choice.setValue(value);
        return choice;
    }
}
