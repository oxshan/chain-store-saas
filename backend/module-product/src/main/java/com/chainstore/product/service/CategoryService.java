package com.chainstore.product.service;

import com.chainstore.product.api.dto.CategoryNode;
import com.chainstore.product.dto.CategoryRspDTO;
import com.chainstore.product.dto.CategorySaveReqDTO;
import java.util.List;
import java.util.Set;

/** 商品分类（最多两级，总部与门店共用）。 */
public interface CategoryService {

    /** 后台分类树，带每个分类的总部商品数。 */
    List<CategoryRspDTO> tree();

    CategoryRspDTO create(CategorySaveReqDTO req);

    CategoryRspDTO update(long id, CategorySaveReqDTO req);

    /** 有子分类或还有总部商品时不能删除。 */
    void delete(long id);

    /** 跨模块 / C 端用的分类树。 */
    List<CategoryNode> nodes();

    /** 分类自身和它的子分类 ID（筛选商品用）；分类不存在时只含自身（查不到商品）。 */
    Set<Long> selfAndChildren(long categoryId);

    /** 校验分类存在（属于当前商户）。 */
    void requireExists(long categoryId);
}
