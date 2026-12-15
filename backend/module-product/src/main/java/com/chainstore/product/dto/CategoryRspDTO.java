package com.chainstore.product.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 分类树节点（后台）。 */
@Data
public class CategoryRspDTO {

    private Long id;
    /** 0 = 一级 */
    private Long parentId;
    private String name;
    private Integer sort;
    /** 直接挂在这个分类下的总部商品数 */
    private Integer productCount;
    /** 二级分类，按 sort 升序；没有时为空列表 */
    private List<CategoryRspDTO> children = new ArrayList<>();
}
