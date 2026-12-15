package com.chainstore.inventory.service;

import com.chainstore.common.web.PageResult;
import com.chainstore.inventory.api.dto.StockBizType;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.inventory.dto.StockAdjustReqDTO;
import com.chainstore.inventory.dto.StockBatchInitReqDTO;
import com.chainstore.inventory.dto.StockBatchInitRspDTO;
import com.chainstore.inventory.dto.StockLedgerPageReqDTO;
import com.chainstore.inventory.dto.StockLedgerRspDTO;
import com.chainstore.inventory.dto.StockPageReqDTO;
import com.chainstore.inventory.dto.StockRspDTO;
import com.chainstore.inventory.dto.WarnThresholdUpdateReqDTO;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 库存业务服务。 */
public interface StockService {

    Map<Long, Integer> available(long locationId, Collection<Long> skuIds);

    void deduct(long locationId, List<StockLine> lines, String bizNo);

    void restore(long locationId, List<StockLine> lines, StockBizType bizType, String bizNo);

    void initZero(long locationId, Collection<Long> skuIds);

    PageResult<StockRspDTO> pageStocks(StockPageReqDTO query);

    StockLedgerRspDTO adjust(StockAdjustReqDTO request, Long operatorId);

    StockBatchInitRspDTO batchInit(StockBatchInitReqDTO request, Long operatorId);

    List<StockRspDTO> updateWarnThreshold(WarnThresholdUpdateReqDTO request, Long operatorId);

    PageResult<StockLedgerRspDTO> pageLedgers(StockLedgerPageReqDTO query);
}
