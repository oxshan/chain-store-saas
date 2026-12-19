package archfixture.inventory.service.impl;

import archfixture.order.mapper.GoodOrderMapper;

/** 违规：库存模块实现层跨模块直接依赖订单模块的 Mapper。 */
public class BadCrossModuleMapperCaller {

    private final GoodOrderMapper orderMapper;

    public BadCrossModuleMapperCaller(GoodOrderMapper orderMapper) {
        this.orderMapper = orderMapper;
    }

    public Object load(long id) {
        return orderMapper.selectById(id);
    }
}
