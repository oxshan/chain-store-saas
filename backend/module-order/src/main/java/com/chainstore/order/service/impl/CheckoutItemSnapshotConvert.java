package com.chainstore.order.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.CartOptionBO;
import com.chainstore.order.bo.CheckoutItemBO;
import com.chainstore.order.convert.CartOptionConvert;
import com.chainstore.product.api.dto.OptionType;
import com.chainstore.product.api.dto.ProductOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.json.JsonMapper;

final class CheckoutItemSnapshotConvert {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private CheckoutItemSnapshotConvert() {
    }

    static ItemSnapshot toSnapshot(CheckoutItemBO item) {
        var sku = item.getSku();
        return ItemSnapshot.builder()
                .title(sku.getTitle()).imageKey(sku.getImageKey())
                .specText(sku.getSpecText()).spec(sku.requireSpec())
                .options(options(sku.getOptions(), item.getOptions()))
                .originalPrice(sku.getOriginalPrice()).price(sku.getPrice())
                .sevenDayReturn(sku.getSevenDayReturn()).presaleLeadMinutes(sku.getPresaleLeadMinutes())
                .detail(JSON.createObjectNode()).build();
    }

    private static List<ItemSnapshotOption> options(List<ProductOption> definitions, List<CartOptionBO> choices) {
        if (choices == null || choices.stream().anyMatch(choice -> choice == null || choice.getName() == null)
                || !CartOptionConvert.matches(definitions, choices)) {
            throw new BizException(OrderErrorCode.PRODUCT_UNAVAILABLE);
        }
        record Group(String name, OptionType type) {}
        Map<Group, Integer> counts = new HashMap<>();
        Set<Long> ids = new HashSet<>();
        List<ItemSnapshotOption> options = new ArrayList<>();
        for (ProductOption definition : definitions) {
            if (definition.getOptionId() == null || !ids.add(definition.getOptionId())) {
                throw new BizException(OrderErrorCode.PRODUCT_UNAVAILABLE);
            }
            Group group = new Group(definition.getName(), definition.getType());
            int occurrence = counts.merge(group, 1, Integer::sum) - 1;
            choices.stream().filter(choice -> group.name().equals(choice.getName())
                            && group.type() == choice.getType() && occurrence == choice.getOccurrence())
                    .findFirst().ifPresent(choice -> options.add(new ItemSnapshotOption(
                            definition.getOptionId(), group.name(), group.type().name(), choice.getValue())));
        }
        return options;
    }
}
