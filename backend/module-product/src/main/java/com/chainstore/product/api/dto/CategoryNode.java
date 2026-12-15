package com.chainstore.product.api.dto;

import java.util.List;

/**
 * 商品分类树节点（{@code prd_category}，最多两级）。
 *
 * @param id       分类 ID
 * @param name     名称
 * @param sort     排序值，小的在前
 * @param children 二级分类，按 sort 升序；没有时为空列表
 */
public record CategoryNode(long id, String name, int sort, List<CategoryNode> children) {

    public CategoryNode {
        children = children == null ? List.of() : List.copyOf(children);
    }
}
