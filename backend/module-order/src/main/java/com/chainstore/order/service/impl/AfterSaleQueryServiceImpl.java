package com.chainstore.order.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.web.CursorCodec;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.common.web.PageResult;
import com.chainstore.fulfillment.api.ShipmentApi;
import com.chainstore.fulfillment.api.ShipmentTraceApi;
import com.chainstore.fulfillment.api.dto.ShipmentTraceSummaryDTO;
import com.chainstore.order.api.OrderErrorCode;
import com.chainstore.order.bo.AfterSaleFilterBO;
import com.chainstore.order.bo.AfterSaleLineBO;
import com.chainstore.order.bo.AfterSaleRowBO;
import com.chainstore.order.bo.OrderCursorBO;
import com.chainstore.order.convert.AfterSaleQueryConvert;
import com.chainstore.order.dto.AfterSaleDetailRspDTO;
import com.chainstore.order.dto.AfterSaleSummaryRspDTO;
import com.chainstore.order.dto.MallAfterSaleCursorReqDTO;
import com.chainstore.order.dto.MerchantAfterSalePageReqDTO;
import com.chainstore.order.enums.AfterSaleEvent;
import com.chainstore.order.enums.AfterSaleStatus;
import com.chainstore.order.enums.AfterSaleType;
import com.chainstore.order.mapper.AfterSaleQueryMapper;
import com.chainstore.order.service.AfterSaleQueryService;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AfterSaleQueryServiceImpl implements AfterSaleQueryService {
    private final MerchantApi merchants;
    private final StoreLocationApi locations;
    private final AfterSaleQueryMapper mapper;
    private final ShipmentApi shipments;
    private final ShipmentTraceApi traces;

    @Override
    public CursorPageResult<AfterSaleSummaryRspDTO> listMall(
            String shopCode, long customerId, MallAfterSaleCursorReqDTO query) {
        var cursor = CursorCodec.decode(query.getCursor(), OrderCursorBO.class);
        if (cursor != null && (cursor.getId() == null || cursor.getId() <= 0)) {
            throw new BizException(CommonErrorCode.CURSOR_INVALID);
        }
        var filter = AfterSaleFilterBO.builder().customerId(customerId).status(query.getStatus())
                .afterSaleNo(query.getAfterSaleNo()).orderNo(query.getOrderNo())
                .cursorId(cursor == null ? null : cursor.getId()).build();
        return MerchantContext.callAs(merchants.requireOpenShop(shopCode).id(), () -> {
            int size = query.getPageSize();
            var rows = mapper.listMall(filter, size + 1);
            boolean more = rows.size() > size;
            var page = more ? rows.subList(0, size) : rows;
            String next = more ? CursorCodec.encode(new OrderCursorBO(page.getLast().getId())) : null;
            return new CursorPageResult<>(summaries(page), next, more);
        });
    }

    @Override
    public AfterSaleDetailRspDTO mallDetail(String shopCode, long customerId, long id) {
        return MerchantContext.callAs(merchants.requireOpenShop(shopCode).id(),
                () -> detail(AfterSaleFilterBO.builder().customerId(customerId).id(id).build()));
    }

    @Override
    public PageResult<AfterSaleSummaryRspDTO> pageMerchant(MerchantAfterSalePageReqDTO query) {
        var filter = AfterSaleFilterBO.builder().locationIds(StaffContext.locationScope().orElse(null))
                .storeId(query.getStoreId()).locationId(query.getLocationId()).status(query.getStatus())
                .afterSaleNo(query.getAfterSaleNo()).orderNo(query.getOrderNo()).build();
        var page = mapper.pageMerchant(query.toPage(Map.of("createdAt", "sale.created_at", "id", "sale.id")), filter);
        return PageResult.of(summaries(page.getRecords()), query, page.getTotal());
    }

    @Override
    public AfterSaleDetailRspDTO merchantDetail(long id) {
        return detail(AfterSaleFilterBO.builder().locationIds(StaffContext.locationScope().orElse(null)).id(id).build());
    }

    private List<AfterSaleSummaryRspDTO> summaries(List<AfterSaleRowBO> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        var lines = mapper.lines(rows.stream().map(AfterSaleRowBO::getId).toList()).stream()
                .collect(Collectors.groupingBy(AfterSaleLineBO::getAfterSaleId));
        var names = locationNames(rows);
        return rows.stream().map(sale -> {
            AfterSaleQueryChecks.freight(sale, lines.getOrDefault(sale.getId(), List.of()));
            return AfterSaleQueryConvert.summary(sale, names.get(sale.getLocationId()));
        }).toList();
    }

    private Map<Long, String> locationNames(List<AfterSaleRowBO> rows) {
        return locations.findByIds(rows.stream().map(AfterSaleRowBO::getLocationId).distinct().toList())
                .stream().collect(Collectors.toMap(LocationInfo::getId, LocationInfo::getName));
    }

    private AfterSaleDetailRspDTO detail(AfterSaleFilterBO filter) {
        var sale = mapper.detail(filter);
        if (sale == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        var lines = mapper.lines(List.of(sale.getId()));
        long freight = AfterSaleQueryChecks.freight(sale, lines);
        var shipment = shipments.findReturnShipment(sale.getShopOrderId(), sale.getId()).orElse(null);
        AfterSaleQueryChecks.shipment(sale, lines, shipment);
        ShipmentTraceSummaryDTO trace = null;
        if (shipment != null) {
            trace = traces.getTracesByShipmentId(shipment.getId());
            AfterSaleQueryChecks.trace(shipment, trace);
        }
        var summary = AfterSaleQueryConvert.summary(sale, locationNames(List.of(sale)).get(sale.getLocationId()));
        return AfterSaleQueryConvert.detail(sale, summary, lines, freight,
                actions(sale, filter.getCustomerId() != null), shipment, trace);
    }

    private List<AfterSaleEvent> actions(AfterSaleRowBO sale, boolean customer) {
        if (sale.getType() != AfterSaleType.RETURN_REFUND) {
            return List.of();
        }
        if (customer) {
            return sale.getStatus() == AfterSaleStatus.PENDING_RETURN
                    ? List.of(AfterSaleEvent.RETURN_SHIPMENT) : List.of();
        }
        if (!StaffContext.require().hasPermission("after-sale:manage")) {
            return List.of();
        }
        return switch (sale.getStatus()) {
            case PENDING_REVIEW -> List.of(AfterSaleEvent.APPROVE, AfterSaleEvent.REJECT);
            case PENDING_RECEIVE -> List.of(AfterSaleEvent.CONFIRM_RECEIPT, AfterSaleEvent.REJECT_RECEIPT);
            default -> List.of();
        };
    }
}
