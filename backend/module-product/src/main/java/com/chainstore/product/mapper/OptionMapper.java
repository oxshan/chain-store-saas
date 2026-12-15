package com.chainstore.product.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.product.model.Option;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 加购选项。SQL 在 {@code resources/mapper/product/OptionMapper.xml}；商户条件由多租户插件自动加。 */
@Mapper
public interface OptionMapper extends BaseMapper<Option> {

    /** 这些商品的加购项，按 ID 升序（即设置顺序）。 */
    List<Option> selectByProductIds(@Param("productIds") Collection<Long> productIds);
}
