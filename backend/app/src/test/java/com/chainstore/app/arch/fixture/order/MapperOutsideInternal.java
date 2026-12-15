package com.chainstore.app.arch.fixture.order;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.app.arch.fixture.order.internal.GoodOrderEntity;

/** 违规：Mapper 不在 internal 包里。 */
public interface MapperOutsideInternal extends BaseMapper<GoodOrderEntity> {
}
