package com.chainstore.store.convert;

import com.chainstore.common.region.Region;
import com.chainstore.common.region.RegionService;
import com.chainstore.store.api.dto.BranchInfo;
import com.chainstore.store.api.dto.BranchStatus;
import com.chainstore.store.api.dto.BusinessHours;
import com.chainstore.store.api.dto.LocationInfo;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import com.chainstore.store.api.dto.ProductSyncMode;
import com.chainstore.store.api.dto.RelationType;
import com.chainstore.store.dto.BusinessHoursReqDTO;
import com.chainstore.store.dto.LocationRspDTO;
import com.chainstore.store.dto.MallLocationRspDTO;
import com.chainstore.store.model.BranchRelation;
import com.chainstore.store.model.Location;
import java.util.Comparator;
import java.util.List;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** 库存点 model ↔ dto / api dto 转换。 */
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
                .businessHours(parseBusinessHours(location.getBusinessHours(), json))
                .build();
    }

    public static LocationRspDTO toRsp(Location location, BranchRelation relation, RegionService regions, JsonMapper json) {
        return LocationRspDTO.builder()
                .id(location.getId())
                .type(LocationType.valueOf(location.getType()))
                .hqWarehouse(Boolean.TRUE.equals(location.getHqWarehouse()))
                .name(location.getName())
                .code(location.getCode())
                .provinceCode(location.getProvinceCode())
                .provinceName(regionName(regions, location.getProvinceCode()))
                .cityCode(location.getCityCode())
                .cityName(regionName(regions, location.getCityCode()))
                .districtCode(location.getDistrictCode())
                .districtName(regionName(regions, location.getDistrictCode()))
                .address(location.getAddress())
                .lat(location.getLat())
                .lng(location.getLng())
                .phone(location.getPhone())
                .businessHours(parseBusinessHours(location.getBusinessHours(), json))
                .pickupEnabled(Boolean.TRUE.equals(location.getPickupEnabled()))
                .status(LocationStatus.valueOf(location.getStatus()))
                .relationType(relation == null ? null : RelationType.valueOf(relation.getRelationType()))
                .productSyncMode(relation == null ? null : ProductSyncMode.valueOf(relation.getProductSyncMode()))
                .branchStatus(relation == null ? null : BranchStatus.valueOf(relation.getStatus()))
                .createdAt(location.getCreatedAt())
                .updatedAt(location.getUpdatedAt())
                .build();
    }

    public static MallLocationRspDTO toMallRsp(Location location, Integer distanceMeters, RegionService regions, JsonMapper json) {
        return MallLocationRspDTO.builder()
                .id(location.getId())
                .name(location.getName())
                .code(location.getCode())
                .provinceCode(location.getProvinceCode())
                .provinceName(regionName(regions, location.getProvinceCode()))
                .cityCode(location.getCityCode())
                .cityName(regionName(regions, location.getCityCode()))
                .districtCode(location.getDistrictCode())
                .districtName(regionName(regions, location.getDistrictCode()))
                .address(location.getAddress())
                .lat(location.getLat())
                .lng(location.getLng())
                .phone(location.getPhone())
                .businessHours(parseBusinessHours(location.getBusinessHours(), json))
                .pickupEnabled(Boolean.TRUE.equals(location.getPickupEnabled()))
                .distanceMeters(distanceMeters)
                .build();
    }

    public static BranchInfo toBranchInfo(BranchRelation relation, Location location) {
        return BranchInfo.builder()
                .branchId(relation.getBranchId())
                .parentId(relation.getParentId())
                .name(location.getName())
                .code(location.getCode())
                .locationType(LocationType.valueOf(location.getType()))
                .locationStatus(LocationStatus.valueOf(location.getStatus()))
                .relationType(RelationType.valueOf(relation.getRelationType()))
                .productSyncMode(ProductSyncMode.valueOf(relation.getProductSyncMode()))
                .status(BranchStatus.valueOf(relation.getStatus()))
                .build();
    }

    /** 营业时间 JSON → 按 weekday 升序的列表；未设置为空列表。 */
    public static List<BusinessHours> parseBusinessHours(String raw, JsonMapper json) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return json.readValue(raw, HOURS).stream()
                .sorted(Comparator.comparing(BusinessHours::getWeekday, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    /** 营业时间入参 → JSON；为空返回 null。 */
    public static String serializeBusinessHours(List<BusinessHoursReqDTO> items, JsonMapper json) {
        if (items == null || items.isEmpty()) {
            return null;
        }
        List<BusinessHours> sorted = items.stream()
                .map(i -> BusinessHours.builder().weekday(i.getWeekday()).open(i.getOpen()).close(i.getClose()).build())
                .sorted(Comparator.comparing(BusinessHours::getWeekday))
                .toList();
        return json.writeValueAsString(sorted);
    }

    private static String regionName(RegionService regions, String code) {
        if (code == null || code.isBlank() || regions == null) {
            return null;
        }
        return regions.find(code).map(Region::name).orElse(null);
    }
}
