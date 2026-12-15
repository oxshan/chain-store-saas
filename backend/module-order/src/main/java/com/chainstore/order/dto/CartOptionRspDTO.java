package com.chainstore.order.dto;

import com.chainstore.product.api.dto.OptionType;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class CartOptionRspDTO {

    private String name;
    private OptionType type;
    private String value;
}
