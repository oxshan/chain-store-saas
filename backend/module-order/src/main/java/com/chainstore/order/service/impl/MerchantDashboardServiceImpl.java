package com.chainstore.order.service.impl;

import com.chainstore.common.security.StaffContext;
import com.chainstore.inventory.api.StockAlertSummaryApi;
import com.chainstore.member.api.MemberStatsApi;
import com.chainstore.order.bo.MerchantDashboardPendingCountsBO;
import com.chainstore.order.bo.MerchantDashboardScopeQueryBO;
import com.chainstore.order.bo.MerchantDashboardStoreOrderStatBO;
import com.chainstore.order.bo.MerchantDashboardTodaySummaryBO;
import com.chainstore.order.convert.MerchantDashboardConvert;
import com.chainstore.order.dto.MerchantDashboardOverviewRspDTO;
import com.chainstore.order.dto.MerchantDashboardStoreOrderRspDTO;
import com.chainstore.order.mapper.MerchantDashboardMapper;
import com.chainstore.order.service.MerchantDashboardService;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 商户后台概况首页聚合服务实现。 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MerchantDashboardServiceImpl implements MerchantDashboardService {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final MerchantDashboardMapper dashboardMapper;
    private final StoreLocationApi storeLocationApi;
    private final StockAlertSummaryApi stockAlertSummaryApi;
    private final MemberStatsApi memberStatsApi;
    private final Clock clock;

    @Override
    public MerchantDashboardOverviewRspDTO getOverview(Long locationId) {
        StaffContext.require();
        Optional<Set<Long>> staffScopeOpt = StaffContext.locationScope();

        ZonedDateTime now = clock.instant().atZone(BUSINESS_ZONE);
        LocalDate today = now.toLocalDate();
        LocalTime nowTime = now.toLocalTime();
        LocalDateTime todayStart = today.atStartOfDay();
        LocalDateTime tomorrowStart = today.plusDays(1).atStartOfDay();

        // 新增会员为商户级指标，不按门店过滤，按当前商户上下文隔离
        long newMemberCount = memberStatsApi.countNewMembers(todayStart, tomorrowStart);

        boolean allLocationsAccess = staffScopeOpt.isEmpty();
        List<LocationInfo> visibleLocations = resolveVisibleLocations(staffScopeOpt, locationId);
        if (visibleLocations.isEmpty()) {
            return MerchantDashboardConvert.toEmptyOverview(newMemberCount);
        }

        boolean merchantWideUnfiltered = allLocationsAccess && locationId == null;
        List<Long> visibleLocationIds = visibleLocations.stream().map(LocationInfo::getId).toList();
        List<Long> scopedOrderLocations = allLocationsAccess ? null : visibleLocationIds;
        List<Long> scopedAfterSaleAndStockLocations = merchantWideUnfiltered ? null : visibleLocationIds;

        MerchantDashboardScopeQueryBO query = MerchantDashboardScopeQueryBO.builder()
                .requestedLocationId(locationId)
                .scopeLocationIds(scopedOrderLocations)
                .nowDate(today)
                .nowTime(nowTime)
                .startInclusive(todayStart)
                .endExclusive(tomorrowStart)
                .build();

        MerchantDashboardPendingCountsBO pendingCounts = dashboardMapper.selectShopPendingCounts(query);
        long pendingAfterSaleCount = dashboardMapper.countPendingReviewAfterSales(scopedAfterSaleAndStockLocations);
        long stockWarningCount = stockAlertSummaryApi.countWarningStocks(scopedAfterSaleAndStockLocations);
        MerchantDashboardTodaySummaryBO todaySummary = dashboardMapper.selectShopTodayPaidSummary(query);

        List<MerchantDashboardStoreOrderRspDTO> storeOrders;
        if (locationId != null) {
            storeOrders = List.of(
                    MerchantDashboardConvert.toSingleStoreOrder(visibleLocations.getFirst(), todaySummary));
        } else {
            List<MerchantDashboardStoreOrderStatBO> rawStoreStats = dashboardMapper.selectShopTodayStoreOrders(query);
            Map<Long, MerchantDashboardStoreOrderStatBO> statsByLocationId = rawStoreStats == null
                    ? Map.of()
                    : rawStoreStats.stream()
                            .filter(stat -> stat.getLocationId() != null)
                            .collect(Collectors.toMap(
                                    MerchantDashboardStoreOrderStatBO::getLocationId,
                                    Function.identity(),
                                    (a, b) -> a));
            storeOrders = MerchantDashboardConvert.buildStoreOrders(visibleLocations, statsByLocationId);
        }

        return MerchantDashboardConvert.toOverview(
                pendingCounts,
                pendingAfterSaleCount,
                stockWarningCount,
                todaySummary,
                newMemberCount,
                storeOrders);
    }

    private List<LocationInfo> resolveVisibleLocations(Optional<Set<Long>> staffScopeOpt, Long requestedLocationId) {
        List<LocationInfo> accessible;
        if (staffScopeOpt.isEmpty()) {
            accessible = storeLocationApi.listAll();
        } else {
            Set<Long> scopeIds = staffScopeOpt.get();
            if (scopeIds.isEmpty()) {
                return List.of();
            }
            accessible = storeLocationApi.findByIds(scopeIds);
        }
        if (accessible == null || accessible.isEmpty()) {
            return List.of();
        }
        if (requestedLocationId == null) {
            return accessible;
        }
        return accessible.stream()
                .filter(loc -> requestedLocationId.equals(loc.getId()))
                .toList();
    }
}
