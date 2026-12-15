package com.chainstore.order.bo;

import com.chainstore.product.api.dto.OptionType;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonPropertyOrder({"name", "type", "occurrence", "value"})
public class CartOptionBO {

    private String name;
    private OptionType type;
    private int occurrence;
    private String value;
}
