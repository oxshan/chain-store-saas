package com.chainstore.product.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.product.api.dto.CategoryNode;
import com.chainstore.product.bo.CategoryCountBO;
import com.chainstore.product.convert.CategoryConvert;
import com.chainstore.product.dto.CategoryRspDTO;
import com.chainstore.product.dto.CategorySaveReqDTO;
import com.chainstore.product.mapper.CategoryMapper;
import com.chainstore.product.mapper.ProductMapper;
import com.chainstore.product.model.Category;
import com.chainstore.product.service.CategoryService;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryServiceImpl implements CategoryService {

    private final CategoryMapper categories;
    private final ProductMapper products;

    public CategoryServiceImpl(CategoryMapper categories, ProductMapper products) {
        this.categories = categories;
        this.products = products;
    }

    @Override
    public List<CategoryRspDTO> tree() {
        Map<Long, Long> counts = new HashMap<>();
        for (CategoryCountBO row : products.countHqGroupByCategory()) {
            counts.put(row.getCategoryId(), row.getProductCount());
        }
        return CategoryConvert.toTree(categories.selectAll(), counts);
    }

    @Override
    @Transactional
    public CategoryRspDTO create(CategorySaveReqDTO req) {
        Category category = CategoryConvert.toModel(req);
        checkParent(null, category.getParentId());
        categories.insert(category);
        return CategoryConvert.toRsp(category, Map.of());
    }

    @Override
    @Transactional
    public CategoryRspDTO update(long id, CategorySaveReqDTO req) {
        Category existing = require(id);
        Category category = CategoryConvert.toModel(req);
        checkParent(existing, category.getParentId());
        category.setId(id);
        categories.updateById(category);
        Category saved = require(id);
        return CategoryConvert.toRsp(saved, Map.of(id, products.countHqByCategory(id)));
    }

    @Override
    @Transactional
    public void delete(long id) {
        Category category = require(id);
        if (categories.countChildren(id) > 0) {
            throw new BizException(ProductErrorCode.CATEGORY_HAS_CHILDREN, category.getName());
        }
        long used = products.countHqByCategory(id);
        if (used > 0) {
            throw new BizException(ProductErrorCode.CATEGORY_IN_USE, used);
        }
        categories.deleteById(id);
    }

    @Override
    public List<CategoryNode> nodes() {
        return CategoryConvert.toNodes(categories.selectAll());
    }

    @Override
    public Set<Long> selfAndChildren(long categoryId) {
        Set<Long> ids = new LinkedHashSet<>();
        ids.add(categoryId);
        for (Category c : categories.selectAll()) {
            if (c.getParentId() == categoryId) {
                ids.add(c.getId());
            }
        }
        return ids;
    }

    @Override
    public void requireExists(long categoryId) {
        require(categoryId);
    }

    private Category require(long id) {
        Category category = categories.selectById(id);
        if (category == null) {
            throw new BizException(ProductErrorCode.CATEGORY_NOT_FOUND);
        }
        return category;
    }

    /** 最多两级：上级必须是一级分类；自己有子分类时不能挂到别的分类下。 */
    private void checkParent(Category self, long parentId) {
        if (parentId == 0L) {
            return;
        }
        if (self != null && self.getId() == parentId) {
            throw new BizException(ProductErrorCode.CATEGORY_TOO_DEEP);
        }
        Category parent = require(parentId);
        if (parent.getParentId() != 0L) {
            throw new BizException(ProductErrorCode.CATEGORY_TOO_DEEP);
        }
        if (self != null && categories.countChildren(self.getId()) > 0) {
            throw new BizException(ProductErrorCode.CATEGORY_TOO_DEEP);
        }
    }
}
