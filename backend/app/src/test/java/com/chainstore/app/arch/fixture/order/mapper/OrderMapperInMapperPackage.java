package com.chainstore.app.arch.fixture.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.app.arch.fixture.order.internal.GoodOrderEntity;

/** 合规：Mapper 在本模块的 mapper 包里（CONVENTIONS 1.1）。 */
public interface OrderMapperInMapperPackage extends BaseMapper<GoodOrderEntity> {
}
