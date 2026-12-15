package com.chainstore.store.convert;

import com.chainstore.store.api.dto.BusinessHours;
import com.chainstore.store.api.dto.LocationInfo;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import com.chainstore.store.internal.Location;
import java.util.Comparator;
import java.util.List;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** 库存点 model → api dto。 */
public final class LocationConvert {

    private static final TypeReference<List<BusinessHours>> HOURS = new TypeReference<>() {
    };

    private LocationConvert() {
    }

    public static LocationInfo toInfo(Location location, JsonMapper json) {
        return LocationInfo.builder()
                .id(location.getId())
                .type(LocationType.valueOf(location.getType()))
                .name(location.getName())
                .code(location.getCode())
                .pickupEnabled(Boolean.TRUE.equals(location.getPickupEnabled()))
                .status(LocationStatus.valueOf(location.getStatus()))
                .hqWarehouse(Boolean.TRUE.equals(location.getHqWarehouse()))
                .provinceCode(location.getProvinceCode())
                .cityCode(location.getCityCode())
                .districtCode(location.getDistrictCode())
                .address(location.getAddress())
                .lat(location.getLat())
                .lng(location.getLng())
                .phone(location.getPhone())
                .businessHours(businessHours(location.getBusinessHours(), json))
                .build();
    }

    /** 营业时间 JSON → 按 weekday 升序的列表；未设置为空列表。 */
    static List<BusinessHours> businessHours(String raw, JsonMapper json) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return json.readValue(raw, HOURS).stream()
                .sorted(Comparator.comparing(BusinessHours::getWeekday, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }
}
