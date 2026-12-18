package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.inventory.api.StockAlertSummaryApi;
import com.chainstore.member.api.MemberStatsApi;
import com.chainstore.order.bo.MerchantDashboardPendingCountsBO;
import com.chainstore.order.bo.MerchantDashboardScopeQueryBO;
import com.chainstore.order.bo.MerchantDashboardStoreOrderStatBO;
import com.chainstore.order.bo.MerchantDashboardTodaySummaryBO;
import com.chainstore.order.dto.MerchantDashboardOverviewRspDTO;
import com.chainstore.order.dto.MerchantDashboardStoreOrderRspDTO;
import com.chainstore.order.mapper.MerchantDashboardMapper;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MerchantDashboardServiceImplTest {

    // 2026-12-18T16:30:00Z == 2026-12-19T00:30:00+08:00 (Asia/Shanghai)
    private static final Clock FIXED_UTC_CLOCK = Clock.fixed(Instant.parse("2026-12-18T16:30:00Z"), ZoneOffset.UTC);

    @Mock
    private MerchantDashboardMapper dashboardMapper;
    @Mock
    private StoreLocationApi storeLocationApi;
    @Mock
    private StockAlertSummaryApi stockAlertSummaryApi;
    @Mock
    private MemberStatsApi memberStatsApi;

    private MerchantDashboardServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new MerchantDashboardServiceImpl(
                dashboardMapper, storeLocationApi, stockAlertSummaryApi, memberStatsApi, FIXED_UTC_CLOCK);
    }

    @AfterEach
    void tearDown() {
        StaffContext.clear();
    }

    @Test
    void requiresStaffContext() {
        assertThatThrownBy(() -> service.getOverview(null))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(CommonErrorCode.UNAUTHORIZED);
    }

    @Test
    void ownerWithoutLocationIdAggregatesAllStoresWithAsiaShanghaiDayWindow() {
        StaffContext.set(new StaffAccess(1L, 1L, "OWNER", true, Set.of(), Set.of("dashboard:view")));
        LocationInfo storeB = LocationInfo.builder().id(202L).name("徐汇店").build();
        LocationInfo storeA = LocationInfo.builder().id(101L).name("静安店").build();
        LocationInfo storeC = LocationInfo.builder().id(303L).name("陆家嘴店").build();

        LocalDateTime todayStart = LocalDateTime.of(2026, 12, 19, 0, 0);
        LocalDateTime tomorrowStart = LocalDateTime.of(2026, 12, 20, 0, 0);

        when(storeLocationApi.listAll()).thenReturn(List.of(storeB, storeA, storeC));
        when(memberStatsApi.countNewMembers(todayStart, tomorrowStart)).thenReturn(6L);
        when(dashboardMapper.selectShopPendingCounts(any()))
                .thenReturn(new MerchantDashboardPendingCountsBO(4L, 3L, 1L));
        when(dashboardMapper.countPendingReviewAfterSales(null)).thenReturn(2L);
        when(stockAlertSummaryApi.countWarningStocks(null)).thenReturn(5L);
        when(dashboardMapper.selectShopTodayPaidSummary(any()))
                .thenReturn(new MerchantDashboardTodaySummaryBO(4L, 30005L));
        when(dashboardMapper.selectShopTodayStoreOrders(any())).thenReturn(List.of(
                new MerchantDashboardStoreOrderStatBO(202L, 2L, 18000L),
                new MerchantDashboardStoreOrderStatBO(101L, 2L, 12005L)));

        MerchantDashboardOverviewRspDTO overview = service.getOverview(null);

        assertThat(overview.getPending().getPendingShipmentCount()).isEqualTo(4L);
        assertThat(overview.getPending().getPendingPickupCount()).isEqualTo(3L);
        assertThat(overview.getPending().getOverduePickupCount()).isEqualTo(1L);
        assertThat(overview.getPending().getPendingAfterSaleCount()).isEqualTo(2L);
        assertThat(overview.getPending().getStockWarningCount()).isEqualTo(5L);

        assertThat(overview.getToday().getPaidAmount()).isEqualTo(30005L);
        assertThat(overview.getToday().getOrderCount()).isEqualTo(4L);
        assertThat(overview.getToday().getAvgOrderAmount()).isEqualTo(7501L);
        assertThat(overview.getToday().getNewMemberCount()).isEqualTo(6L);

        assertThat(overview.getStoreOrders()).extracting(
                        MerchantDashboardStoreOrderRspDTO::getLocationId,
                        MerchantDashboardStoreOrderRspDTO::getLocationName,
                        MerchantDashboardStoreOrderRspDTO::getOrderCount,
                        MerchantDashboardStoreOrderRspDTO::getPaidAmount)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(101L, "静安店", 2L, 12005L),
                        org.assertj.core.groups.Tuple.tuple(202L, "徐汇店", 2L, 18000L),
                        org.assertj.core.groups.Tuple.tuple(303L, "陆家嘴店", 0L, 0L));

        ArgumentCaptor<MerchantDashboardScopeQueryBO> queryCaptor = ArgumentCaptor.forClass(
                MerchantDashboardScopeQueryBO.class);
        verify(dashboardMapper).selectShopPendingCounts(queryCaptor.capture());
        MerchantDashboardScopeQueryBO captured = queryCaptor.getValue();
        assertThat(captured.getRequestedLocationId()).isNull();
        assertThat(captured.getScopeLocationIds()).isNull();
        assertThat(captured.getNowDate()).isEqualTo(LocalDate.of(2026, 12, 19));
        assertThat(captured.getNowTime()).isEqualTo(LocalTime.of(0, 30));
        assertThat(captured.getStartInclusive()).isEqualTo(todayStart);
        assertThat(captured.getEndExclusive()).isEqualTo(tomorrowStart);
    }

    @Test
    void ownerWithForeignOrMissingLocationIdReturnsZeroOrdersAndEmptyStoreOrders() {
        StaffContext.set(new StaffAccess(1L, 1L, "OWNER", true, Set.of(), Set.of("dashboard:view")));
        LocalDateTime todayStart = LocalDateTime.of(2026, 12, 19, 0, 0);
        LocalDateTime tomorrowStart = LocalDateTime.of(2026, 12, 20, 0, 0);

        when(storeLocationApi.listAll()).thenReturn(List.of(LocationInfo.builder().id(101L).name("静安店").build()));
        when(memberStatsApi.countNewMembers(todayStart, tomorrowStart)).thenReturn(3L);

        MerchantDashboardOverviewRspDTO overview = service.getOverview(999L);

        assertThat(overview.getPending().getPendingShipmentCount()).isZero();
        assertThat(overview.getPending().getPendingPickupCount()).isZero();
        assertThat(overview.getPending().getOverduePickupCount()).isZero();
        assertThat(overview.getPending().getPendingAfterSaleCount()).isZero();
        assertThat(overview.getPending().getStockWarningCount()).isZero();
        assertThat(overview.getToday().getPaidAmount()).isZero();
        assertThat(overview.getToday().getOrderCount()).isZero();
        assertThat(overview.getToday().getAvgOrderAmount()).isZero();
        assertThat(overview.getToday().getNewMemberCount()).isEqualTo(3L);
        assertThat(overview.getStoreOrders()).isEmpty();
        verifyNoInteractions(dashboardMapper, stockAlertSummaryApi);
    }

    @Test
    void ownerWithValidLocationIdFiltersToThatSingleStore() {
        StaffContext.set(new StaffAccess(1L, 1L, "OWNER", true, Set.of(), Set.of("dashboard:view")));
        LocationInfo storeA = LocationInfo.builder().id(101L).name("静安店").build();
        LocationInfo storeB = LocationInfo.builder().id(202L).name("徐汇店").build();
        LocalDateTime todayStart = LocalDateTime.of(2026, 12, 19, 0, 0);
        LocalDateTime tomorrowStart = LocalDateTime.of(2026, 12, 20, 0, 0);

        when(storeLocationApi.listAll()).thenReturn(List.of(storeA, storeB));
        when(memberStatsApi.countNewMembers(todayStart, tomorrowStart)).thenReturn(1L);
        when(dashboardMapper.selectShopPendingCounts(any()))
                .thenReturn(new MerchantDashboardPendingCountsBO(1L, 2L, 1L));
        when(dashboardMapper.countPendingReviewAfterSales(List.of(101L))).thenReturn(1L);
        when(stockAlertSummaryApi.countWarningStocks(List.of(101L))).thenReturn(2L);
        when(dashboardMapper.selectShopTodayPaidSummary(any()))
                .thenReturn(new MerchantDashboardTodaySummaryBO(0L, 0L));

        MerchantDashboardOverviewRspDTO overview = service.getOverview(101L);

        assertThat(overview.getPending().getStockWarningCount()).isEqualTo(2L);
        assertThat(overview.getToday().getAvgOrderAmount()).isZero();
        assertThat(overview.getStoreOrders()).singleElement().satisfies(item -> {
            assertThat(item.getLocationId()).isEqualTo(101L);
            assertThat(item.getLocationName()).isEqualTo("静安店");
            assertThat(item.getOrderCount()).isZero();
            assertThat(item.getPaidAmount()).isZero();
        });
    }

    @Test
    void storeManagerWithUnauthorizedLocationIdReturnsEmptyIntersection() {
        StaffContext.set(new StaffAccess(2L, 2L, "STORE_MANAGER", false, Set.of(101L), Set.of("dashboard:view")));
        LocalDateTime todayStart = LocalDateTime.of(2026, 12, 19, 0, 0);
        LocalDateTime tomorrowStart = LocalDateTime.of(2026, 12, 20, 0, 0);

        when(storeLocationApi.findByIds(Set.of(101L)))
                .thenReturn(List.of(LocationInfo.builder().id(101L).name("静安店").build()));
        when(memberStatsApi.countNewMembers(todayStart, tomorrowStart)).thenReturn(2L);

        MerchantDashboardOverviewRspDTO overview = service.getOverview(202L);

        assertThat(overview.getPending().getPendingShipmentCount()).isZero();
        assertThat(overview.getPending().getPendingAfterSaleCount()).isZero();
        assertThat(overview.getPending().getStockWarningCount()).isZero();
        assertThat(overview.getToday().getOrderCount()).isZero();
        assertThat(overview.getToday().getNewMemberCount()).isEqualTo(2L);
        assertThat(overview.getStoreOrders()).isEmpty();
        verifyNoInteractions(dashboardMapper, stockAlertSummaryApi);
    }

    @Test
    void storeManagerWithEmptyScopeReturnsEmptyOverviewWithoutStoreQuery() {
        StaffContext.set(new StaffAccess(3L, 3L, "CLERK", false, Set.of(), Set.of("dashboard:view")));
        LocalDateTime todayStart = LocalDateTime.of(2026, 12, 19, 0, 0);
        LocalDateTime tomorrowStart = LocalDateTime.of(2026, 12, 20, 0, 0);
        when(memberStatsApi.countNewMembers(todayStart, tomorrowStart)).thenReturn(4L);

        MerchantDashboardOverviewRspDTO overview = service.getOverview(null);

        assertThat(overview.getToday().getNewMemberCount()).isEqualTo(4L);
        assertThat(overview.getStoreOrders()).isEmpty();
        verifyNoInteractions(storeLocationApi, dashboardMapper, stockAlertSummaryApi);
    }
}
