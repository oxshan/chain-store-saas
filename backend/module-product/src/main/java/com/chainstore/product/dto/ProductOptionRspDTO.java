package com.chainstore.product.dto;

import com.chainstore.product.api.dto.OptionType;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 加购项。 */
@Data
public class ProductOptionRspDTO {

    private Long id;
    private String name;
    private OptionType type;
    private Boolean required;
    /** SELECT 的可选值；TEXT 为空列表 */
    private List<String> choices = new ArrayList<>();
}
