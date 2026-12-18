package com.chainstore.order.convert;

import com.chainstore.order.bo.MerchantDashboardPendingCountsBO;
import com.chainstore.order.bo.MerchantDashboardStoreOrderStatBO;
import com.chainstore.order.bo.MerchantDashboardTodaySummaryBO;
import com.chainstore.order.dto.MerchantDashboardOverviewRspDTO;
import com.chainstore.order.dto.MerchantDashboardPendingRspDTO;
import com.chainstore.order.dto.MerchantDashboardStoreOrderRspDTO;
import com.chainstore.order.dto.MerchantDashboardTodayRspDTO;
import com.chainstore.store.api.dto.LocationInfo;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** 商户后台概况首页 BO → DTO 转换与排序组装。 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class MerchantDashboardConvert {

    private static final Comparator<MerchantDashboardStoreOrderRspDTO> STORE_ORDER_COMPARATOR = Comparator
            .comparingLong(MerchantDashboardStoreOrderRspDTO::getOrderCount).reversed()
            .thenComparing(MerchantDashboardStoreOrderRspDTO::getLocationId, Comparator.nullsLast(Long::compareTo));

    public static MerchantDashboardOverviewRspDTO toEmptyOverview(long newMemberCount) {
        return MerchantDashboardOverviewRspDTO.builder()
                .pending(MerchantDashboardPendingRspDTO.builder()
                        .pendingShipmentCount(0L)
                        .pendingPickupCount(0L)
                        .overduePickupCount(0L)
                        .pendingAfterSaleCount(0L)
                        .stockWarningCount(0L)
                        .build())
                .today(MerchantDashboardTodayRspDTO.builder()
                        .paidAmount(0L)
                        .orderCount(0L)
                        .avgOrderAmount(0L)
                        .newMemberCount(newMemberCount)
                        .build())
                .storeOrders(List.of())
                .build();
    }

    public static MerchantDashboardOverviewRspDTO toOverview(
            MerchantDashboardPendingCountsBO pendingCounts,
            long pendingAfterSaleCount,
            long stockWarningCount,
            MerchantDashboardTodaySummaryBO todaySummary,
            long newMemberCount,
            List<MerchantDashboardStoreOrderRspDTO> storeOrders) {
        long pendingShipmentCount = pendingCounts == null ? 0L : pendingCounts.getPendingShipmentCount();
        long pendingPickupCount = pendingCounts == null ? 0L : pendingCounts.getPendingPickupCount();
        long overduePickupCount = pendingCounts == null ? 0L : pendingCounts.getOverduePickupCount();

        long orderCount = todaySummary == null ? 0L : todaySummary.getOrderCount();
        long paidAmount = todaySummary == null ? 0L : todaySummary.getPaidAmount();
        long avgOrderAmount = calculateAvgOrderAmount(paidAmount, orderCount);

        return MerchantDashboardOverviewRspDTO.builder()
                .pending(MerchantDashboardPendingRspDTO.builder()
                        .pendingShipmentCount(pendingShipmentCount)
                        .pendingPickupCount(pendingPickupCount)
                        .overduePickupCount(overduePickupCount)
                        .pendingAfterSaleCount(pendingAfterSaleCount)
                        .stockWarningCount(stockWarningCount)
                        .build())
                .today(MerchantDashboardTodayRspDTO.builder()
                        .paidAmount(paidAmount)
                        .orderCount(orderCount)
                        .avgOrderAmount(avgOrderAmount)
                        .newMemberCount(newMemberCount)
                        .build())
                .storeOrders(storeOrders == null ? List.of() : List.copyOf(storeOrders))
                .build();
    }

    public static List<MerchantDashboardStoreOrderRspDTO> buildStoreOrders(
            List<LocationInfo> visibleLocations,
            Map<Long, MerchantDashboardStoreOrderStatBO> statsByLocationId) {
        if (visibleLocations == null || visibleLocations.isEmpty()) {
            return List.of();
        }
        return visibleLocations.stream()
                .map(location -> {
                    MerchantDashboardStoreOrderStatBO stat = statsByLocationId == null
                            ? null
                            : statsByLocationId.get(location.getId());
                    return MerchantDashboardStoreOrderRspDTO.builder()
                            .locationId(location.getId())
                            .locationName(location.getName())
                            .orderCount(stat == null ? 0L : stat.getOrderCount())
                            .paidAmount(stat == null ? 0L : stat.getPaidAmount())
                            .build();
                })
                .sorted(STORE_ORDER_COMPARATOR)
                .toList();
    }

    public static MerchantDashboardStoreOrderRspDTO toSingleStoreOrder(
            LocationInfo location,
            MerchantDashboardTodaySummaryBO todaySummary) {
        long orderCount = todaySummary == null ? 0L : todaySummary.getOrderCount();
        long paidAmount = todaySummary == null ? 0L : todaySummary.getPaidAmount();
        return MerchantDashboardStoreOrderRspDTO.builder()
                .locationId(location.getId())
                .locationName(location.getName())
                .orderCount(orderCount)
                .paidAmount(paidAmount)
                .build();
    }

    public static long calculateAvgOrderAmount(long paidAmount, long orderCount) {
        return orderCount <= 0L ? 0L : paidAmount / orderCount;
    }
}
