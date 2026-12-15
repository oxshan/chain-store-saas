package com.chainstore.app.arch.fixture.order.mapperlike;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.app.arch.fixture.order.internal.GoodOrderEntity;

/** 违规：包名只是以 mapper 开头（mapperlike），不是 mapper 包。 */
public interface MapperInLookalikePackage extends BaseMapper<GoodOrderEntity> {
}
