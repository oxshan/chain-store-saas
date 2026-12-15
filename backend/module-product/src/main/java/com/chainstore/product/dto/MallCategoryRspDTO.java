package com.chainstore.product.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** C 端分类导航的节点。 */
@Data
public class MallCategoryRspDTO {

    private Long id;
    private String name;
    /** 二级分类；没有时为空列表 */
    private List<MallCategoryRspDTO> children = new ArrayList<>();
}
