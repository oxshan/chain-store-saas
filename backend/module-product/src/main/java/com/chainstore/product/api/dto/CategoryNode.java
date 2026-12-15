package com.chainstore.product.api.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 商品分类树节点（{@code prd_category}，最多两级）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CategoryNode {

    /** 分类 ID */
    private Long id;

    /** 名称 */
    private String name;

    /** 排序值，小的在前 */
    private Integer sort;

    /** 二级分类，按 sort 升序；没有时为空列表 */
    @Builder.Default
    private List<CategoryNode> children = new ArrayList<>();
}
