package com.chainstore.product.api.dto;

import java.util.List;

/**
 * 商品的加购项定义（{@code prd_option}）。第一期加购项不加价。
 *
 * @param optionId 加购项 ID（实际售卖商品上的那一条：独立库存为副本的，共享库存为总部的）
 * @param name     名称，如「蜡烛」「生日牌文字」
 * @param type     类型
 * @param required 是否必填
 * @param choices  {@link OptionType#SELECT} 的可选值，按设置顺序；{@link OptionType#TEXT} 为空列表
 */
public record ProductOption(long optionId, String name, OptionType type, boolean required, List<String> choices) {

    public ProductOption {
        choices = choices == null ? List.of() : List.copyOf(choices);
    }
}
