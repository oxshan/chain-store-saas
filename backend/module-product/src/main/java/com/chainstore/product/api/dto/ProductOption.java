package com.chainstore.product.api.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 商品的加购项定义（{@code prd_option}）。第一期加购项不加价。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductOption {

    /** 加购项 ID（实际售卖商品上的那一条：独立库存为副本的，共享库存为总部的） */
    private Long optionId;

    /** 名称，如「蜡烛」「生日牌文字」 */
    private String name;

    /** 类型 */
    private OptionType type;

    /** 是否必填 */
    private Boolean required;

    /** {@link OptionType#SELECT} 的可选值，按设置顺序；{@link OptionType#TEXT} 为空列表 */
    @Builder.Default
    private List<String> choices = new ArrayList<>();
}
