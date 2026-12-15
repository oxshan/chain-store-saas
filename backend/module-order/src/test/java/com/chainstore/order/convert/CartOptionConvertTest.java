package com.chainstore.order.convert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.order.dto.CartOptionReqDTO;
import com.chainstore.product.api.dto.OptionType;
import com.chainstore.product.api.dto.ProductOption;
import java.util.List;
import org.junit.jupiter.api.Test;

class CartOptionConvertTest {

    private final ProductOption candle = new ProductOption(11L, "蜡烛", OptionType.SELECT, true, List.of("一根", "两根"));
    private final ProductOption card = new ProductOption(12L, "贺卡", OptionType.TEXT, false, List.of());

    @Test
    void emptyOptionsAlwaysHashTheEmptyArray() {
        String empty = CartOptionConvert.normalize(List.of(card), null);
        assertThat(empty).isEqualTo("[]").isEqualTo(CartOptionConvert.normalize(List.of(), List.of()));
        assertThat(CartOptionConvert.hash(empty)).isEqualTo("d751713988987e9331980363e24189ce");
    }

    @Test
    void orderWhitespaceAndStoreSpecificIdsDoNotAffectIdentity() {
        String first = CartOptionConvert.normalize(List.of(candle, card),
                List.of(choice(12, " 生日快乐 "), choice(11, "一根")));
        candle.setOptionId(21L);
        card.setOptionId(22L);
        String second = CartOptionConvert.normalize(List.of(card, candle),
                List.of(choice(21, "一根"), choice(22, "生日快乐")));
        assertThat(second).isEqualTo(first);
        assertThat(CartOptionConvert.matches(List.of(card, candle), CartOptionConvert.read(first))).isTrue();
        candle.setChoices(List.of("两根"));
        assertThat(CartOptionConvert.matches(List.of(card, candle), CartOptionConvert.read(first))).isFalse();
        assertThat(CartOptionConvert.matches(List.of(card), CartOptionConvert.read(first))).isFalse();
    }

    @Test
    void duplicateNamesRemainDistinctAndNewRequiredChoicesInvalidateOldRows() {
        ProductOption another = new ProductOption(13L, "贺卡", OptionType.TEXT, false, List.of());
        List<ProductOption> definitions = List.of(card, another);
        String first = CartOptionConvert.normalize(definitions, List.of(choice(12, "祝福")));
        String second = CartOptionConvert.normalize(definitions, List.of(choice(13, "祝福")));
        assertThat(CartOptionConvert.hash(first)).isNotEqualTo(CartOptionConvert.hash(second));
        assertThat(CartOptionConvert.matches(definitions, CartOptionConvert.read(second))).isTrue();
        another.setRequired(true);
        assertThat(CartOptionConvert.matches(definitions, CartOptionConvert.read(first))).isFalse();
    }

    @Test
    void rejectsMissingRequiredUnknownDuplicateAndInvalidChoices() {
        for (List<CartOptionReqDTO> choices : List.of(List.<CartOptionReqDTO>of(), List.of(choice(11, "三根")),
                List.of(choice(11, "一根"), choice(12, " ")), List.of(choice(11, "一根"), choice(11, "两根")),
                List.of(choice(11, "一根"), choice(99, "非法")))) {
            assertThatThrownBy(() -> CartOptionConvert.normalize(List.of(candle, card), choices))
                    .isInstanceOfSatisfying(BizException.class, error -> assertThat(error.code()).isEqualTo(100001));
        }
    }

    private CartOptionReqDTO choice(long id, String value) {
        CartOptionReqDTO choice = new CartOptionReqDTO();
        choice.setOptionId(id);
        choice.setValue(value);
        return choice;
    }
}
