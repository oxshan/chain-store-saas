package com.chainstore.order.convert;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.web.ValidationErrors;
import com.chainstore.order.bo.CartOptionBO;
import com.chainstore.order.dto.CartOptionReqDTO;
import com.chainstore.order.dto.CartOptionRspDTO;
import com.chainstore.product.api.dto.OptionType;
import com.chainstore.product.api.dto.ProductOption;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.util.DigestUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

public final class CartOptionConvert {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<List<CartOptionBO>> OPTIONS = new TypeReference<>() {};
    private static final Comparator<CartOptionBO> ORDER = Comparator.comparing(CartOptionBO::getName)
            .thenComparing(CartOptionBO::getType).thenComparingInt(CartOptionBO::getOccurrence);

    private CartOptionConvert() {
    }

    public static String normalize(List<ProductOption> definitions, List<CartOptionReqDTO> choices) {
        return JSON.writeValueAsString(normalizeOptions(definitions, choices));
    }

    public static List<CartOptionBO> normalizeOptions(List<ProductOption> definitions, List<CartOptionReqDTO> choices) {
        Map<Long, String> values = new HashMap<>();
        if (choices != null) {
            for (CartOptionReqDTO choice : choices) {
                if (values.put(choice.getOptionId(), choice.getValue().strip()) != null) {
                    throw invalid("请勿重复选择加购项");
                }
            }
        }
        List<CartOptionBO> options = new ArrayList<>();
        for (ProductOption definition : definitions) {
            String value = values.remove(definition.getOptionId());
            if (value == null && !definition.getRequired()) {
                continue;
            }
            if (!accepts(definition, value)) {
                throw invalid("请检查必填加购项和可选值");
            }
            options.add(CartOptionBO.builder()
                    .name(definition.getName()).type(definition.getType())
                    .occurrence(occurrence(definitions, definition)).value(value).build());
        }
        if (!values.isEmpty()) {
            throw invalid("加购项不存在，请刷新商品详情");
        }
        options.sort(ORDER);
        return options;
    }

    public static String hash(String normalized) {
        return DigestUtils.md5DigestAsHex(normalized.getBytes(StandardCharsets.UTF_8));
    }

    public static List<CartOptionBO> read(String optionsJson) {
        return JSON.readValue(optionsJson, OPTIONS);
    }

    public static boolean matches(List<ProductOption> definitions, List<CartOptionBO> options) {
        int matched = 0;
        for (ProductOption definition : definitions) {
            int occurrence = occurrence(definitions, definition);
            CartOptionBO choice = options.stream()
                    .filter(option -> option.getName().equals(definition.getName())
                            && option.getType() == definition.getType() && option.getOccurrence() == occurrence)
                    .findFirst().orElse(null);
            if (choice == null && !definition.getRequired()) {
                continue;
            }
            if (choice == null || !accepts(definition, choice.getValue())) {
                return false;
            }
            matched++;
        }
        return matched == options.size();
    }

    public static CartOptionRspDTO toResponse(CartOptionBO option) {
        return CartOptionRspDTO.builder()
                .name(option.getName()).type(option.getType()).value(option.getValue()).build();
    }

    private static int occurrence(List<ProductOption> definitions, ProductOption current) {
        int ordinal = 0;
        for (ProductOption definition : definitions) {
            if (definition == current) {
                break;
            }
            if (current.getName().equals(definition.getName()) && current.getType() == definition.getType()) {
                ordinal++;
            }
        }
        return ordinal;
    }

    private static boolean accepts(ProductOption definition, String value) {
        return value != null && !value.isBlank() && (definition.getType() == OptionType.TEXT
                || definition.getChoices().stream().map(String::strip).anyMatch(value::equals));
    }

    private static BizException invalid(String message) {
        return BizException.withData(CommonErrorCode.PARAM_INVALID,
                new ValidationErrors(List.of(new ValidationErrors.FieldError("options", message))));
    }
}
