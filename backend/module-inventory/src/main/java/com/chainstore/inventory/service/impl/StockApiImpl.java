package com.chainstore.inventory.service.impl;

import com.chainstore.inventory.api.StockApi;
import com.chainstore.inventory.api.dto.StockBizType;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.inventory.service.StockService;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** {@link StockApi} 的跨模块实现。 */
@Service
public class StockApiImpl implements StockApi {

    private final StockService stockService;

    public StockApiImpl(StockService stockService) {
        this.stockService = stockService;
    }

    @Override
    public Map<Long, Integer> available(long locationId, Collection<Long> skuIds) {
        return stockService.available(locationId, skuIds);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void deduct(long locationId, List<StockLine> lines, String bizNo) {
        stockService.deduct(locationId, lines, bizNo);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void restore(long locationId, List<StockLine> lines, StockBizType bizType, String bizNo) {
        stockService.restore(locationId, lines, bizType, bizNo);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void initZero(long locationId, Collection<Long> skuIds) {
        stockService.initZero(locationId, skuIds);
    }
}
