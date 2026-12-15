package com.chainstore.mall.dto;

import com.chainstore.product.api.dto.OptionType;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端商品加购项定义。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallSkuOptionRspDTO {

    private Long id;
    private String name;
    private OptionType type;
    private Boolean required;

    @Builder.Default
    private List<String> choices = new ArrayList<>();
}
