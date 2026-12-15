package com.chainstore.product.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.product.model.SyncPolicy;
import org.apache.ibatis.annotations.Mapper;

/** 商品同步字段策略。SQL 在 {@code resources/mapper/product/SyncPolicyMapper.xml}；商户条件由多租户插件自动加。 */
@Mapper
public interface SyncPolicyMapper extends BaseMapper<SyncPolicy> {

    /** 当前商户的策略；还没设置过时为 null。 */
    SyncPolicy selectCurrent();
}
