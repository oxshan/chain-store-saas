package com.chainstore.app.arch.fixture.order.api;

import com.chainstore.app.arch.fixture.order.internal.GoodOrderEntity;

/** 违规：api 把 internal 的实体暴露出去。 */
public interface LeakyOrderApi {
    GoodOrderEntity find(long id);
}
