package com.chainstore.mall.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端商品分类树节点。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallCategoryRspDTO {

    private Long id;
    private String name;
    private Integer sort;

    @Builder.Default
    private List<MallCategoryRspDTO> children = new ArrayList<>();
}
