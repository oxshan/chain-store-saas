package com.chainstore.order.convert;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.order.bo.MerchantDashboardStoreOrderStatBO;
import com.chainstore.order.dto.MerchantDashboardStoreOrderRspDTO;
import com.chainstore.store.api.dto.LocationInfo;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MerchantDashboardConvertTest {

    @Test
    void calculateAvgOrderAmountHandlesZeroWithoutDivisionByZero() {
        assertThat(MerchantDashboardConvert.calculateAvgOrderAmount(0L, 0L)).isZero();
        assertThat(MerchantDashboardConvert.calculateAvgOrderAmount(1000L, 0L)).isZero();
        assertThat(MerchantDashboardConvert.calculateAvgOrderAmount(1000L, 3L)).isEqualTo(333L);
        assertThat(MerchantDashboardConvert.calculateAvgOrderAmount(12000L, 4L)).isEqualTo(3000L);
    }

    @Test
    void buildStoreOrdersZeroFillsAndSortsByOrderCountDescThenLocationIdAsc() {
        LocationInfo store30 = LocationInfo.builder().id(30L).name("三店").build();
        LocationInfo store10 = LocationInfo.builder().id(10L).name("一店").build();
        LocationInfo store20 = LocationInfo.builder().id(20L).name("二店").build();
        LocationInfo store40 = LocationInfo.builder().id(40L).name("四店").build();

        Map<Long, MerchantDashboardStoreOrderStatBO> stats = Map.of(
                30L, new MerchantDashboardStoreOrderStatBO(30L, 2L, 8000L),
                20L, new MerchantDashboardStoreOrderStatBO(20L, 5L, 25000L),
                10L, new MerchantDashboardStoreOrderStatBO(10L, 2L, 9000L));

        List<MerchantDashboardStoreOrderRspDTO> result = MerchantDashboardConvert.buildStoreOrders(
                List.of(store30, store10, store20, store40), stats);

        assertThat(result).extracting(
                        MerchantDashboardStoreOrderRspDTO::getLocationId,
                        MerchantDashboardStoreOrderRspDTO::getLocationName,
                        MerchantDashboardStoreOrderRspDTO::getOrderCount,
                        MerchantDashboardStoreOrderRspDTO::getPaidAmount)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(20L, "二店", 5L, 25000L),
                        org.assertj.core.groups.Tuple.tuple(10L, "一店", 2L, 9000L),
                        org.assertj.core.groups.Tuple.tuple(30L, "三店", 2L, 8000L),
                        org.assertj.core.groups.Tuple.tuple(40L, "四店", 0L, 0L));
    }
}
