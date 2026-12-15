package com.chainstore.inventory.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.common.error.BizException;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.json.ApiDateTime;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.inventory.api.InventoryErrorCode;
import com.chainstore.inventory.api.dto.StockBizType;
import com.chainstore.inventory.api.dto.StockLine;
import com.chainstore.inventory.api.dto.StockShortage;
import com.chainstore.inventory.convert.StockConvert;
import com.chainstore.inventory.convert.StockLedgerConvert;
import com.chainstore.inventory.dto.StockAdjustReqDTO;
import com.chainstore.inventory.dto.StockBatchInitItemReqDTO;
import com.chainstore.inventory.dto.StockBatchInitReqDTO;
import com.chainstore.inventory.dto.StockBatchInitRspDTO;
import com.chainstore.inventory.dto.StockLedgerPageReqDTO;
import com.chainstore.inventory.dto.StockLedgerRspDTO;
import com.chainstore.inventory.dto.StockPageReqDTO;
import com.chainstore.inventory.dto.StockRspDTO;
import com.chainstore.inventory.dto.WarnThresholdItemReqDTO;
import com.chainstore.inventory.dto.WarnThresholdUpdateReqDTO;
import com.chainstore.inventory.mapper.SkuStockMapper;
import com.chainstore.inventory.mapper.StockLedgerMapper;
import com.chainstore.inventory.model.SkuStock;
import com.chainstore.inventory.model.StockLedger;
import com.chainstore.inventory.service.StockService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 库存核心服务实现。 */
@Service
public class StockServiceImpl implements StockService {

    private static final int MAX_BIZ_NO_LENGTH = 64;
    private static final int MAX_BATCH_SIZE = 200;
    private static final String DEFAULT_BATCH_INIT_REASON = "批量录入初始库存";

    private static final Map<String, String> STOCK_SORT_COLUMNS = Map.of(
            "available", "available",
            "warnThreshold", "warn_threshold",
            "updatedAt", "updated_at",
            "skuId", "sku_id",
            "id", "id");

    private static final Map<String, String> LEDGER_SORT_COLUMNS = Map.of(
            "createdAt", "created_at",
            "id", "id");

    private final SkuStockMapper stockMapper;
    private final StockLedgerMapper ledgerMapper;
    private final LocationAccessHelper locationAccessHelper;
    private final SnowflakeIdGenerator idGenerator;
    private final Clock clock;

    public StockServiceImpl(
            SkuStockMapper stockMapper,
            StockLedgerMapper ledgerMapper,
            LocationAccessHelper locationAccessHelper,
            SnowflakeIdGenerator idGenerator,
            Clock clock) {
        this.stockMapper = stockMapper;
        this.ledgerMapper = ledgerMapper;
        this.locationAccessHelper = locationAccessHelper;
        this.idGenerator = idGenerator;
        this.clock = clock;
    }

    @Override
    public Map<Long, Integer> available(long locationId, Collection<Long> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return Map.of();
        }
        Set<Long> uniqueIds = new LinkedHashSet<>();
        for (Long skuId : skuIds) {
            if (skuId == null || skuId <= 0) {
                throw new IllegalArgumentException("skuId 必须为正整数");
            }
            uniqueIds.add(skuId);
        }
        List<SkuStock> stocks = stockMapper.selectByLocationAndSkuIds(locationId, uniqueIds);
        Map<Long, Integer> found = new HashMap<>(stocks.size());
        for (SkuStock stock : stocks) {
            found.put(stock.getSkuId(), stock.getAvailable() == null ? 0 : stock.getAvailable());
        }
        Map<Long, Integer> result = new LinkedHashMap<>(uniqueIds.size());
        for (Long skuId : uniqueIds) {
            result.put(skuId, found.getOrDefault(skuId, 0));
        }
        return result;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void deduct(long locationId, List<StockLine> lines, String bizNo) {
        validateBizNo(bizNo);
        TreeMap<Long, Integer> merged = mergeAndValidateLines(lines);

        Set<Long> existingSkus = new HashSet<>(
                ledgerMapper.selectExistingSkuIdsByBiz(StockBizType.ORDER_DEDUCT, bizNo, merged.keySet()));
        List<Map.Entry<Long, Integer>> pending = new ArrayList<>();
        for (Map.Entry<Long, Integer> entry : merged.entrySet()) {
            if (!existingSkus.contains(entry.getKey())) {
                pending.add(entry);
            }
        }
        if (pending.isEmpty()) {
            return;
        }

        LocalDateTime now = LocalDateTime.now(clock);
        List<StockShortage> shortages = new ArrayList<>();
        List<StockLedger> ledgersToInsert = new ArrayList<>(pending.size());

        for (Map.Entry<Long, Integer> entry : pending) {
            long skuId = entry.getKey();
            int qty = entry.getValue();
            int updated = stockMapper.deductAvailable(locationId, skuId, qty, now, null);
            if (updated == 0) {
                SkuStock current = stockMapper.selectByLocationAndSkuForShare(locationId, skuId);
                int currentAvailable = current == null || current.getAvailable() == null ? 0 : current.getAvailable();
                shortages.add(StockShortage.builder()
                        .skuId(skuId)
                        .requested(qty)
                        .available(currentAvailable)
                        .build());
            } else if (shortages.isEmpty()) {
                SkuStock after = stockMapper.selectByLocationAndSku(locationId, skuId);
                ledgersToInsert.add(buildLedger(
                        locationId, skuId, -qty, after.getAvailable(),
                        StockBizType.ORDER_DEDUCT, bizNo, "下单扣减", null));
            }
        }

        if (!shortages.isEmpty()) {
            throw BizException.withData(InventoryErrorCode.STOCK_NOT_ENOUGH, shortages);
        }

        for (StockLedger ledger : ledgersToInsert) {
            ledgerMapper.insert(ledger);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void restore(long locationId, List<StockLine> lines, StockBizType bizType, String bizNo) {
        if (bizType != StockBizType.ORDER_CANCEL_RETURN && bizType != StockBizType.REFUND_RETURN) {
            throw new IllegalArgumentException("restore 仅支持 ORDER_CANCEL_RETURN 或 REFUND_RETURN，收到：" + bizType);
        }
        validateBizNo(bizNo);
        TreeMap<Long, Integer> merged = mergeAndValidateLines(lines);

        Set<Long> existingSkus = new HashSet<>(
                ledgerMapper.selectExistingSkuIdsByBiz(bizType, bizNo, merged.keySet()));

        LocalDateTime now = LocalDateTime.now(clock);
        String reason = bizType == StockBizType.ORDER_CANCEL_RETURN ? "订单取消回补" : "退款回补";

        for (Map.Entry<Long, Integer> entry : merged.entrySet()) {
            long skuId = entry.getKey();
            if (existingSkus.contains(skuId)) {
                continue;
            }
            int qty = entry.getValue();
            int balanceAfter = addStockCreatingIfAbsent(locationId, skuId, qty, null, now, null);
            StockLedger ledger = buildLedger(locationId, skuId, qty, balanceAfter, bizType, bizNo, reason, null);
            ledgerMapper.insert(ledger);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void initZero(long locationId, Collection<Long> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return;
        }
        TreeSet<Long> sortedIds = new TreeSet<>();
        for (Long skuId : skuIds) {
            if (skuId == null || skuId <= 0) {
                throw new IllegalArgumentException("skuId 必须为正整数");
            }
            sortedIds.add(skuId);
        }
        List<SkuStock> existing = stockMapper.selectByLocationAndSkuIds(locationId, sortedIds);
        Set<Long> existingSet = new HashSet<>(existing.size());
        for (SkuStock stock : existing) {
            existingSet.add(stock.getSkuId());
        }
        for (Long skuId : sortedIds) {
            if (existingSet.contains(skuId)) {
                continue;
            }
            SkuStock stock = newStock(locationId, skuId, 0, 0);
            try {
                stockMapper.insert(stock);
            } catch (DuplicateKeyException ignored) {
                // 并发创建或重复通知时忽略，不重置已有库存
            }
        }
    }

    @Override
    public PageResult<StockRspDTO> pageStocks(StockPageReqDTO query) {
        Collection<Long> scopedLocations = resolveQueryLocationScope(query.getLocationId());
        if (scopedLocations != null && scopedLocations.isEmpty()) {
            return PageResult.of(List.of(), query, 0);
        }
        IPage<SkuStock> page = stockMapper.selectStockPage(
                query.toPage(STOCK_SORT_COLUMNS, SortOrder.desc("updatedAt"), SortOrder.desc("id")),
                query.getLocationId(),
                scopedLocations,
                query.getSkuId(),
                query.getLowStockOnly());
        Set<Long> locationIds = new LinkedHashSet<>();
        for (SkuStock record : page.getRecords()) {
            locationIds.add(record.getLocationId());
        }
        Map<Long, String> locationNames = locationAccessHelper.resolveNames(locationIds);
        return PageResult.of(page, s -> StockConvert.toRsp(s, locationNames));
    }

    @Override
    @Transactional
    public StockLedgerRspDTO adjust(StockAdjustReqDTO request, Long operatorId) {
        StockBizType bizType = request.getBizType();
        if (bizType != StockBizType.MANUAL_IN && bizType != StockBizType.MANUAL_OUT) {
            throw new BizException(InventoryErrorCode.INVALID_PARAM, "业务类型仅支持 MANUAL_IN 或 MANUAL_OUT");
        }
        locationAccessHelper.requireAccessible(request.getLocationId());

        String bizNo = request.getBizNo() == null || request.getBizNo().isBlank()
                ? "MAN" + idGenerator.nextId()
                : request.getBizNo().trim();
        String reason = request.getReason().trim();
        long locationId = request.getLocationId();
        long skuId = request.getSkuId();
        int quantity = request.getQuantity();

        // 若同一 (bizType, bizNo, skuId) 已记账，幂等返回原流水
        StockLedger existingLedger = ledgerMapper.selectByBizAndSkuForShare(bizType, bizNo, skuId);
        if (existingLedger != null) {
            return StockLedgerConvert.toRsp(existingLedger, locationAccessHelper.resolveNames(List.of(locationId)));
        }

        LocalDateTime now = LocalDateTime.now(clock);
        int changeQty;
        int balanceAfter;
        if (bizType == StockBizType.MANUAL_IN) {
            balanceAfter = addStockCreatingIfAbsent(locationId, skuId, quantity, null, now, operatorId);
            changeQty = quantity;
        } else {
            int updated = stockMapper.deductAvailable(locationId, skuId, quantity, now, operatorId);
            if (updated == 0) {
                SkuStock current = stockMapper.selectByLocationAndSkuForShare(locationId, skuId);
                int currentAvailable = current == null || current.getAvailable() == null ? 0 : current.getAvailable();
                throw new BizException(InventoryErrorCode.MANUAL_OUT_NOT_ENOUGH, currentAvailable);
            }
            SkuStock after = stockMapper.selectByLocationAndSku(locationId, skuId);
            balanceAfter = after.getAvailable();
            changeQty = -quantity;
        }

        StockLedger ledger = buildLedger(locationId, skuId, changeQty, balanceAfter, bizType, bizNo, reason, operatorId);
        ledgerMapper.insert(ledger);
        return StockLedgerConvert.toRsp(ledger, locationAccessHelper.resolveNames(List.of(locationId)));
    }

    @Override
    @Transactional
    public StockBatchInitRspDTO batchInit(StockBatchInitReqDTO request, Long operatorId) {
        List<StockBatchInitItemReqDTO> items = request.getItems();
        if (items == null || items.isEmpty()) {
            throw new BizException(InventoryErrorCode.INVALID_PARAM, "录入明细不能为空");
        }
        if (items.size() > MAX_BATCH_SIZE) {
            throw new BizException(InventoryErrorCode.BATCH_INIT_LIMIT_EXCEEDED, MAX_BATCH_SIZE);
        }

        Set<String> seenPairs = new HashSet<>(items.size());
        Set<Long> distinctLocationIds = new LinkedHashSet<>();
        for (StockBatchInitItemReqDTO item : items) {
            String key = item.getLocationId() + ":" + item.getSkuId();
            if (!seenPairs.add(key)) {
                throw new BizException(InventoryErrorCode.DUPLICATE_BATCH_ITEM);
            }
            if (item.getWarnThreshold() != null && item.getWarnThreshold() < 0) {
                throw new BizException(InventoryErrorCode.WARN_THRESHOLD_INVALID);
            }
            distinctLocationIds.add(item.getLocationId());
        }
        for (Long locationId : distinctLocationIds) {
            locationAccessHelper.requireAccessible(locationId);
        }

        List<StockBatchInitItemReqDTO> sortedItems = new ArrayList<>(items);
        sortedItems.sort(Comparator.comparing(StockBatchInitItemReqDTO::getLocationId)
                .thenComparing(StockBatchInitItemReqDTO::getSkuId));

        String bizNo = "INIT" + idGenerator.nextId();
        String reason = request.getReason() == null || request.getReason().isBlank()
                ? DEFAULT_BATCH_INIT_REASON
                : request.getReason().trim();
        LocalDateTime now = LocalDateTime.now(clock);
        Map<Long, String> locationNames = locationAccessHelper.resolveNames(distinctLocationIds);

        List<StockLedgerRspDTO> ledgers = new ArrayList<>(sortedItems.size());
        for (StockBatchInitItemReqDTO item : sortedItems) {
            int balanceAfter = addStockCreatingIfAbsent(
                    item.getLocationId(), item.getSkuId(), item.getQuantity(),
                    item.getWarnThreshold(), now, operatorId);
            StockLedger ledger = buildLedger(
                    item.getLocationId(), item.getSkuId(), item.getQuantity(), balanceAfter,
                    StockBizType.MANUAL_IN, bizNo, reason, operatorId);
            ledgerMapper.insert(ledger);
            ledgers.add(StockLedgerConvert.toRsp(ledger, locationNames));
        }

        return StockBatchInitRspDTO.builder()
                .bizNo(bizNo)
                .count(ledgers.size())
                .ledgers(ledgers)
                .build();
    }

    @Override
    @Transactional
    public List<StockRspDTO> updateWarnThreshold(WarnThresholdUpdateReqDTO request, Long operatorId) {
        List<WarnThresholdItemReqDTO> normalized = normalizeWarnItems(request);
        Set<Long> distinctLocationIds = new LinkedHashSet<>();
        for (WarnThresholdItemReqDTO item : normalized) {
            if (item.getWarnThreshold() == null || item.getWarnThreshold() < 0) {
                throw new BizException(InventoryErrorCode.WARN_THRESHOLD_INVALID);
            }
            distinctLocationIds.add(item.getLocationId());
        }
        for (Long locationId : distinctLocationIds) {
            locationAccessHelper.requireAccessible(locationId);
        }

        List<WarnThresholdItemReqDTO> sorted = new ArrayList<>(normalized);
        sorted.sort(Comparator.comparing(WarnThresholdItemReqDTO::getLocationId)
                .thenComparing(WarnThresholdItemReqDTO::getSkuId));

        LocalDateTime now = LocalDateTime.now(clock);
        Map<Long, String> locationNames = locationAccessHelper.resolveNames(distinctLocationIds);
        List<StockRspDTO> results = new ArrayList<>(sorted.size());

        for (WarnThresholdItemReqDTO item : sorted) {
            int updated = stockMapper.updateWarnThreshold(
                    item.getLocationId(), item.getSkuId(), item.getWarnThreshold(), now, operatorId);
            if (updated == 0) {
                SkuStock created = newStock(item.getLocationId(), item.getSkuId(), 0, item.getWarnThreshold());
                try {
                    stockMapper.insert(created);
                } catch (DuplicateKeyException ignored) {
                    stockMapper.updateWarnThreshold(
                            item.getLocationId(), item.getSkuId(), item.getWarnThreshold(), now, operatorId);
                }
            }
            SkuStock stock = stockMapper.selectByLocationAndSku(item.getLocationId(), item.getSkuId());
            results.add(StockConvert.toRsp(stock, locationNames));
        }
        return results;
    }

    @Override
    public PageResult<StockLedgerRspDTO> pageLedgers(StockLedgerPageReqDTO query) {
        Collection<Long> scopedLocations = resolveQueryLocationScope(query.getLocationId());
        if (scopedLocations != null && scopedLocations.isEmpty()) {
            return PageResult.of(List.of(), query, 0);
        }
        LocalDateTime startAt = parseDateTime(query.getStartAt(), "startAt");
        LocalDateTime endAt = parseDateTime(query.getEndAt(), "endAt");
        if (startAt != null && endAt != null && startAt.isAfter(endAt)) {
            throw new BizException(InventoryErrorCode.INVALID_PARAM, "开始时间不能晚于结束时间");
        }

        IPage<StockLedger> page = ledgerMapper.selectLedgerPage(
                query.toPage(LEDGER_SORT_COLUMNS, SortOrder.desc("createdAt"), SortOrder.desc("id")),
                query.getLocationId(),
                scopedLocations,
                query.getSkuId(),
                query.getBizType(),
                query.getBizNo(),
                startAt,
                endAt);
        Set<Long> locationIds = new LinkedHashSet<>();
        for (StockLedger record : page.getRecords()) {
            locationIds.add(record.getLocationId());
        }
        Map<Long, String> locationNames = locationAccessHelper.resolveNames(locationIds);
        return PageResult.of(page, l -> StockLedgerConvert.toRsp(l, locationNames));
    }

    private Collection<Long> resolveQueryLocationScope(Long requestedLocationId) {
        if (requestedLocationId != null) {
            locationAccessHelper.requireAccessible(requestedLocationId);
            return null;
        }
        Optional<Set<Long>> scope = StaffContext.locationScope();
        return scope.orElse(null);
    }

    private int addStockCreatingIfAbsent(
            long locationId,
            long skuId,
            int quantity,
            Integer warnThreshold,
            LocalDateTime now,
            Long operatorId) {
        int updated = warnThreshold == null
                ? stockMapper.addAvailable(locationId, skuId, quantity, now, operatorId)
                : stockMapper.addAvailableAndWarnThreshold(locationId, skuId, quantity, warnThreshold, now, operatorId);
        if (updated == 0) {
            SkuStock created = newStock(locationId, skuId, quantity, warnThreshold == null ? 0 : warnThreshold);
            try {
                stockMapper.insert(created);
                return quantity;
            } catch (DuplicateKeyException ignored) {
                if (warnThreshold == null) {
                    stockMapper.addAvailable(locationId, skuId, quantity, now, operatorId);
                } else {
                    stockMapper.addAvailableAndWarnThreshold(
                            locationId, skuId, quantity, warnThreshold, now, operatorId);
                }
            }
        }
        SkuStock after = stockMapper.selectByLocationAndSku(locationId, skuId);
        return after.getAvailable();
    }

    private List<WarnThresholdItemReqDTO> normalizeWarnItems(WarnThresholdUpdateReqDTO request) {
        if (request.getItems() != null && !request.getItems().isEmpty()) {
            if (request.getItems().size() > MAX_BATCH_SIZE) {
                throw new BizException(InventoryErrorCode.INVALID_PARAM, "单次最多设置 " + MAX_BATCH_SIZE + " 条");
            }
            return request.getItems();
        }
        if (request.getLocationId() == null || request.getSkuId() == null || request.getWarnThreshold() == null) {
            throw new BizException(InventoryErrorCode.INVALID_PARAM, "请提供 locationId、skuId、warnThreshold 或 items");
        }
        return List.of(WarnThresholdItemReqDTO.builder()
                .locationId(request.getLocationId())
                .skuId(request.getSkuId())
                .warnThreshold(request.getWarnThreshold())
                .build());
    }

    private LocalDateTime parseDateTime(String text, String field) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            Instant instant = ApiDateTime.parse(text, clock.getZone());
            return LocalDateTime.ofInstant(instant, clock.getZone());
        } catch (DateTimeParseException e) {
            throw new BizException(InventoryErrorCode.INVALID_PARAM, field + " 时间格式不正确");
        }
    }

    private static void validateBizNo(String bizNo) {
        if (bizNo == null || bizNo.isBlank() || bizNo.length() > MAX_BIZ_NO_LENGTH) {
            throw new IllegalArgumentException("bizNo 不能为空且不能超过 " + MAX_BIZ_NO_LENGTH + " 字符");
        }
    }

    private static TreeMap<Long, Integer> mergeAndValidateLines(List<StockLine> lines) {
        if (lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("库存变动行不能为空");
        }
        TreeMap<Long, Integer> merged = new TreeMap<>();
        for (StockLine line : lines) {
            if (line == null || line.getSkuId() == null || line.getSkuId() <= 0) {
                throw new IllegalArgumentException("skuId 必须为正整数");
            }
            if (line.getQuantity() == null || line.getQuantity() < 1) {
                throw new IllegalArgumentException("quantity 必须大于 0");
            }
            merged.merge(line.getSkuId(), line.getQuantity(), Math::addExact);
        }
        return merged;
    }

    private static SkuStock newStock(long locationId, long skuId, int available, int warnThreshold) {
        SkuStock stock = new SkuStock();
        stock.setLocationId(locationId);
        stock.setSkuId(skuId);
        stock.setAvailable(available);
        stock.setWarnThreshold(warnThreshold);
        stock.setVersion(0);
        stock.setDeleted(false);
        return stock;
    }

    private static StockLedger buildLedger(
            long locationId,
            long skuId,
            int changeQty,
            int balanceAfter,
            StockBizType bizType,
            String bizNo,
            String reason,
            Long operatorId) {
        StockLedger ledger = new StockLedger();
        ledger.setLocationId(locationId);
        ledger.setSkuId(skuId);
        ledger.setChangeQty(changeQty);
        ledger.setBalanceAfter(balanceAfter);
        ledger.setBizType(bizType);
        ledger.setBizNo(bizNo);
        ledger.setReason(reason);
        ledger.setOperatorId(operatorId);
        return ledger;
    }
}
