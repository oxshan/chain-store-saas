package com.chainstore.mall.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.mall.dto.MallStoreRspDTO;
import com.chainstore.store.api.dto.LocationInfo;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class StoreDistanceSorterTest {

    @Test
    void sortsByDistanceAscendingAndPlacesStoresWithoutCoordinatesLast() {
        LocationInfo far = store(1L, "S01", "徐家汇店", "310100", "上海市徐汇区虹桥路1号", "31.1950", "121.4370");
        LocationInfo near = store(2L, "S02", "静安寺店", "310100", "上海市静安区愚园路188号", "31.2240", "121.4460");
        LocationInfo noCoord = store(3L, "S00", "无坐标店", "310100", "上海市黄浦区", null, null);

        // 顾客在静安寺附近 (31.2230, 121.4450)
        List<MallStoreRspDTO> sorted = StoreDistanceSorter.filterAndSort(
                List.of(far, noCoord, near), true,
                new BigDecimal("31.2230"), new BigDecimal("121.4450"), null, null, code -> "");

        assertThat(sorted).extracting(MallStoreRspDTO::getCode).containsExactly("S02", "S01", "S00");
        assertThat(sorted.get(0).getDistanceMeters()).isLessThan(sorted.get(1).getDistanceMeters());
        assertThat(sorted.get(0).getAmapUri()).startsWith("https://uri.amap.com/marker?position=121.446,31.224&name=");
        assertThat(sorted.get(2).getDistanceMeters()).isNull();
        assertThat(sorted.get(2).getAmapUri()).isNull();
    }

    @Test
    void sortsByCodeWhenNoOriginAndFiltersByCityAndKeyword() {
        LocationInfo sh1 = store(1L, "S02", "静安寺烘焙坊", "310100", "上海市静安区愚园路188号", "31.2240", "121.4460");
        LocationInfo sh2 = store(2L, "S01", "新天地手作店", "310100", "上海市黄浦区马当路245号", "31.2190", "121.4750");
        LocationInfo hz = store(3L, "S03", "杭州西湖店", "330100", "杭州市上城区延安路100号", "30.2590", "120.1650");

        List<MallStoreRspDTO> all = StoreDistanceSorter.filterAndSort(
                List.of(sh1, sh2, hz), false, null, null, null, null, code -> "");
        assertThat(all).extracting(MallStoreRspDTO::getCode).containsExactly("S01", "S02", "S03");

        List<MallStoreRspDTO> shOnly = StoreDistanceSorter.filterAndSort(
                List.of(sh1, sh2, hz), true, null, null, "310100", null, code -> "");
        assertThat(shOnly).extracting(MallStoreRspDTO::getCode).containsExactly("S01", "S02");

        List<MallStoreRspDTO> kw = StoreDistanceSorter.filterAndSort(
                List.of(sh1, sh2, hz), true, null, null, null, "愚园路", code -> "");
        assertThat(kw).extracting(MallStoreRspDTO::getCode).containsExactly("S02");
    }

    private static LocationInfo store(
            long id, String code, String name, String cityCode, String address, String lat, String lng) {
        return LocationInfo.builder()
                .id(id)
                .type(LocationType.STORE)
                .status(LocationStatus.ACTIVE)
                .code(code)
                .name(name)
                .pickupEnabled(true)
                .cityCode(cityCode)
                .address(address)
                .lat(lat != null ? new BigDecimal(lat) : null)
                .lng(lng != null ? new BigDecimal(lng) : null)
                .build();
    }
}
