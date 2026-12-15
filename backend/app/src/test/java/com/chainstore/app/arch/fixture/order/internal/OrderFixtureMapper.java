package com.chainstore.app.arch.fixture.order.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Select;

public interface OrderFixtureMapper extends BaseMapper<GoodOrderEntity> {

    /** 合规 */
    @Select("SELECT id FROM ord_order WHERE status = 'PENDING_PAYMENT'")
    List<Long> ownTablesOnly();

    /** 违规：联表查了库存模块的表 */
    @Select({"SELECT o.id FROM ord_order o", "JOIN inv_sku_stock s ON s.sku_id = o.id"})
    List<Long> joinStock();
}
