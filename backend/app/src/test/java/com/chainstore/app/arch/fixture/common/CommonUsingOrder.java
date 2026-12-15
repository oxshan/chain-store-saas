package com.chainstore.app.arch.fixture.common;

import com.chainstore.app.arch.fixture.inventory.api.StockApi;

/** 违规：common 依赖业务模块（即使是 api 包也不行）。 */
public class CommonUsingOrder {
    public StockApi stock;
}
