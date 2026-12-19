package archfixture.order.service.impl;

import archfixture.inventory.api.StockApi;
import archfixture.order.dto.GoodOrderRspDTO;
import archfixture.order.mapper.GoodOrderMapper;
import archfixture.order.model.GoodOrderEntity;
import archfixture.order.service.GoodOrderService;

/** 合规：位于 service.impl，通过 api 包调用库存模块，使用本模块 Mapper。 */
public class GoodOrderServiceImpl implements GoodOrderService {

    private final StockApi stock;
    private final GoodOrderMapper mapper;

    public GoodOrderServiceImpl(StockApi stock, GoodOrderMapper mapper) {
        this.stock = stock;
        this.mapper = mapper;
    }

    public boolean inStock(long skuId) {
        return stock.available(skuId) > 0;
    }

    @Override
    public GoodOrderRspDTO detail(long id) {
        GoodOrderEntity entity = mapper.selectById(id);
        return new GoodOrderRspDTO(entity == null ? null : entity.getId());
    }
}
