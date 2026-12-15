package com.chainstore.mall.service.impl;

import com.chainstore.common.geo.util.GeoDistance;
import com.chainstore.mall.convert.MallConvert;
import com.chainstore.mall.dto.MallStoreRspDTO;
import com.chainstore.store.api.dto.LocationInfo;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/** C 端门店筛选与距离排序（GCJ-02 Haversine 球面距离）。 */
final class StoreDistanceSorter {

    private StoreDistanceSorter() {
    }

    static List<MallStoreRspDTO> filterAndSort(
            List<LocationInfo> stores,
            boolean expressEnabled,
            BigDecimal lat,
            BigDecimal lng,
            String city,
            String keyword,
            Function<String, String> cityName) {
        if (stores == null || stores.isEmpty()) {
            return new ArrayList<>();
        }
        boolean hasOrigin = lat != null && lng != null;
        String cityFilter = normalize(city);
        String kwFilter = normalize(keyword);

        List<MallStoreRspDTO> result = new ArrayList<>();
        for (LocationInfo store : stores) {
            if (!matchesCity(store, cityFilter, cityName) || !matchesKeyword(store, kwFilter)) {
                continue;
            }
            Long distance = null;
            if (hasOrigin && store.getLat() != null && store.getLng() != null) {
                distance = Math.round(GeoDistance.meters(
                        lng.doubleValue(), lat.doubleValue(),
                        store.getLng().doubleValue(), store.getLat().doubleValue()));
            }
            result.add(MallConvert.toStoreRsp(store, expressEnabled, distance));
        }

        if (hasOrigin) {
            result.sort(Comparator
                    .comparing(MallStoreRspDTO::getDistanceMeters, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(MallStoreRspDTO::getCode, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(MallStoreRspDTO::getId, Comparator.nullsLast(Comparator.naturalOrder())));
        } else {
            result.sort(Comparator
                    .comparing(MallStoreRspDTO::getCode, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(MallStoreRspDTO::getId, Comparator.nullsLast(Comparator.naturalOrder())));
        }
        return result;
    }

    private static boolean matchesCity(LocationInfo store, String cityFilter, Function<String, String> cityName) {
        if (cityFilter == null) {
            return true;
        }
        if (store.getCityCode() != null && (store.getCityCode().equals(cityFilter)
                || cityName.apply(store.getCityCode()).contains(cityFilter))) {
            return true;
        }
        return store.getAddress() != null && store.getAddress().toLowerCase(Locale.ROOT).contains(cityFilter);
    }

    private static boolean matchesKeyword(LocationInfo store, String kwFilter) {
        if (kwFilter == null) {
            return true;
        }
        if (store.getName() != null && store.getName().toLowerCase(Locale.ROOT).contains(kwFilter)) {
            return true;
        }
        return store.getAddress() != null && store.getAddress().toLowerCase(Locale.ROOT).contains(kwFilter);
    }

    private static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed.toLowerCase(Locale.ROOT);
    }
}
