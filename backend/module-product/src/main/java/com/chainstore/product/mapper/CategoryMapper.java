package com.chainstore.product.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.product.model.Category;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 商品分类。SQL 在 {@code resources/mapper/product/CategoryMapper.xml}；商户条件由多租户插件自动加。 */
@Mapper
public interface CategoryMapper extends BaseMapper<Category> {

    /** 当前商户的全部分类，按 sort、id 升序。 */
    List<Category> selectAll();

    /** 某个分类的子分类数。 */
    long countChildren(@Param("parentId") long parentId);
}
