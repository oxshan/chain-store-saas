package com.chainstore.product.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 规格选择器的一组：规格项名称和它的可选值（按设置顺序）。 */
@Data
public class MallSpecGroupRspDTO {

    private String name;
    private List<String> values = new ArrayList<>();
}
