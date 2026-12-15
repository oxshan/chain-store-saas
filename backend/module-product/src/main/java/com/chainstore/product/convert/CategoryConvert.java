package com.chainstore.product.convert;

import com.chainstore.product.api.dto.CategoryNode;
import com.chainstore.product.dto.CategoryRspDTO;
import com.chainstore.product.dto.CategorySaveReqDTO;
import com.chainstore.product.dto.MallCategoryRspDTO;
import com.chainstore.product.model.Category;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 分类的转换。分类列表需已按 sort、id 升序。 */
public final class CategoryConvert {

    private CategoryConvert() {
    }

    public static Category toModel(CategorySaveReqDTO req) {
        Category category = new Category();
        category.setParentId(req.getParentId() == null ? 0L : req.getParentId());
        category.setName(req.getName().trim());
        category.setSort(req.getSort() == null ? 0 : req.getSort());
        return category;
    }

    public static CategoryRspDTO toRsp(Category category, Map<Long, Long> productCounts) {
        CategoryRspDTO dto = new CategoryRspDTO();
        dto.setId(category.getId());
        dto.setParentId(category.getParentId());
        dto.setName(category.getName());
        dto.setSort(category.getSort());
        dto.setProductCount(Math.toIntExact(productCounts.getOrDefault(category.getId(), 0L)));
        return dto;
    }

    /** 后台分类树：一级分类带二级；上级已不存在的二级分类不展示。 */
    public static List<CategoryRspDTO> toTree(List<Category> all, Map<Long, Long> productCounts) {
        Map<Long, CategoryRspDTO> roots = new LinkedHashMap<>();
        for (Category c : all) {
            if (c.getParentId() == 0L) {
                roots.put(c.getId(), toRsp(c, productCounts));
            }
        }
        for (Category c : all) {
            CategoryRspDTO parent = c.getParentId() == 0L ? null : roots.get(c.getParentId());
            if (parent != null) {
                parent.getChildren().add(toRsp(c, productCounts));
            }
        }
        return new ArrayList<>(roots.values());
    }

    /** 跨模块用的分类树。 */
    public static List<CategoryNode> toNodes(List<Category> all) {
        Map<Long, CategoryNode> roots = new LinkedHashMap<>();
        for (Category c : all) {
            if (c.getParentId() == 0L) {
                roots.put(c.getId(), CategoryNode.builder().id(c.getId()).name(c.getName()).sort(c.getSort()).build());
            }
        }
        for (Category c : all) {
            CategoryNode parent = c.getParentId() == 0L ? null : roots.get(c.getParentId());
            if (parent != null) {
                parent.getChildren().add(CategoryNode.builder().id(c.getId()).name(c.getName()).sort(c.getSort()).build());
            }
        }
        return new ArrayList<>(roots.values());
    }

    public static List<MallCategoryRspDTO> toMall(List<CategoryNode> nodes) {
        List<MallCategoryRspDTO> result = new ArrayList<>();
        for (CategoryNode node : nodes) {
            MallCategoryRspDTO dto = new MallCategoryRspDTO();
            dto.setId(node.getId());
            dto.setName(node.getName());
            dto.setChildren(toMall(node.getChildren()));
            result.add(dto);
        }
        return result;
    }

    /** 分类展示名：二级分类为「一级 / 二级」；不存在时为空串。 */
    public static String displayName(Long categoryId, Map<Long, Category> byId) {
        Category c = categoryId == null ? null : byId.get(categoryId);
        if (c == null) {
            return "";
        }
        Category parent = c.getParentId() == 0L ? null : byId.get(c.getParentId());
        return parent == null ? c.getName() : parent.getName() + " / " + c.getName();
    }
}
