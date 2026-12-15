package com.chainstore.app.arch.fixture.order.internal;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/** 违规：注解加在接口上，整个 Mapper 的所有方法都会跳过多租户插件。 */
@InterceptorIgnore(tenantLine = "true")
public interface ClassLevelTenantBypassMapper extends BaseMapper<GoodOrderEntity> {
}
