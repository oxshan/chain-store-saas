package com.chainstore.store.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.region.RegionService;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.PlanLimits;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.store.api.StoreErrorCode;
import com.chainstore.store.api.dto.BranchStatus;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import com.chainstore.store.api.dto.ProductSyncMode;
import com.chainstore.store.api.dto.RelationType;
import com.chainstore.store.convert.LocationConvert;
import com.chainstore.store.dto.BusinessHoursReqDTO;
import com.chainstore.store.dto.LocationCreateReqDTO;
import com.chainstore.store.dto.LocationQueryReqDTO;
import com.chainstore.store.dto.LocationRspDTO;
import com.chainstore.store.dto.LocationStatusReqDTO;
import com.chainstore.store.dto.LocationUpdateReqDTO;
import com.chainstore.store.mapper.BranchRelationMapper;
import com.chainstore.store.mapper.LocationMapper;
import com.chainstore.store.model.BranchRelation;
import com.chainstore.store.model.Location;
import com.chainstore.store.service.LocationService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** 商户后台门店 / 仓库管理实现。 */
@Service
public class LocationServiceImpl implements LocationService {

    private final LocationMapper locations;
    private final BranchRelationMapper relations;
    private final MerchantApi merchantApi;
    private final RegionService regionService;
    private final JsonMapper json;
    private final Clock clock;

    public LocationServiceImpl(
            LocationMapper locations,
            BranchRelationMapper relations,
            MerchantApi merchantApi,
            RegionService regionService,
            JsonMapper json,
            Clock clock) {
        this.locations = locations;
        this.relations = relations;
        this.merchantApi = merchantApi;
        this.regionService = regionService;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public List<LocationRspDTO> list(LocationQueryReqDTO query) {
        Optional<Set<Long>> scope = StaffContext.locationScope();
        if (scope.isPresent() && scope.get().isEmpty()) {
            return List.of();
        }
        String type = query != null && query.getType() != null ? query.getType().name() : null;
        String status = query != null && query.getStatus() != null ? query.getStatus().name() : null;
        String keyword = query != null && query.getKeyword() != null && !query.getKeyword().isBlank()
                ? query.getKeyword().trim()
                : null;

        List<Location> rows = locations.selectFiltered(type, status, keyword, scope.orElse(null));
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, BranchRelation> relationMap = relations.selectAllActiveAndDetached().stream()
                .collect(Collectors.toMap(BranchRelation::getBranchId, Function.identity(), (a, b) -> a));

        return rows.stream()
                .map(loc -> LocationConvert.toRsp(loc, relationMap.get(loc.getId()), regionService, json))
                .toList();
    }

    @Override
    public LocationRspDTO get(long id) {
        Location location = requireExisting(id);
        StaffContext.requireLocation(id);
        BranchRelation relation = relations.selectByBranchId(id);
        return LocationConvert.toRsp(location, relation, regionService, json);
    }

    @Override
    @Transactional
    public LocationRspDTO create(LocationCreateReqDTO request) {
        long merchantId = MerchantContext.require();
        MerchantInfo merchant = merchantApi.find(merchantId)
                .orElseThrow(() -> new BizException(PlatformErrorCode.MERCHANT_NOT_FOUND));

        long currentCount = locations.countActiveAndDisabled();
        if (merchant.businessMode() == BusinessMode.SINGLE) {
            if (request.getType() == LocationType.WAREHOUSE) {
                throw new BizException(StoreErrorCode.WAREHOUSE_NOT_ALLOWED_IN_SINGLE);
            }
            if (currentCount >= 1) {
                throw new BizException(StoreErrorCode.SINGLE_MODE_STORE_LIMIT);
            }
        }
        PlanLimits limits = merchantApi.planLimits(merchantId);
        if (currentCount >= limits.maxStores()) {
            throw new BizException(StoreErrorCode.PLAN_STORE_LIMIT_REACHED);
        }

        validateRegion(request.getProvinceCode(), request.getCityCode(), request.getDistrictCode());
        validateBusinessHours(request.getBusinessHours());

        Location location = new Location();
        location.setType(request.getType().name());
        location.setHqWarehouse(false);
        location.setName(request.getName().trim());
        location.setCode(request.getCode().trim());
        location.setProvinceCode(trimToNull(request.getProvinceCode()));
        location.setCityCode(trimToNull(request.getCityCode()));
        location.setDistrictCode(trimToNull(request.getDistrictCode()));
        location.setAddress(trimToNull(request.getAddress()));
        location.setLat(request.getLat());
        location.setLng(request.getLng());
        location.setPhone(trimToNull(request.getPhone()));
        location.setBusinessHours(LocationConvert.serializeBusinessHours(request.getBusinessHours(), json));
        boolean pickupEnabled = request.getType() == LocationType.STORE && Boolean.TRUE.equals(request.getPickupEnabled());
        location.setPickupEnabled(pickupEnabled);
        location.setStatus(LocationStatus.ACTIVE.name());

        try {
            locations.insert(location);
        } catch (DuplicateKeyException e) {
            throw new BizException(StoreErrorCode.LOCATION_CODE_EXISTS);
        }

        BranchRelation relation = new BranchRelation();
        relation.setBranchId(location.getId());
        relation.setParentId(0L);
        relation.setPath("/0/");
        relation.setRelationType(RelationType.DIRECT.name());
        ProductSyncMode syncMode = request.getProductSyncMode() != null ? request.getProductSyncMode() : ProductSyncMode.AUTO;
        relation.setProductSyncMode(syncMode.name());
        relation.setStatus(BranchStatus.ACTIVE.name());
        relation.setJoinedAt(LocalDateTime.now(clock));
        relations.insert(relation);

        return LocationConvert.toRsp(locations.selectById(location.getId()), relation, regionService, json);
    }

    @Override
    @Transactional
    public LocationRspDTO update(long id, LocationUpdateReqDTO request) {
        Location location = requireExisting(id);
        StaffContext.requireLocation(id);

        validateRegion(request.getProvinceCode(), request.getCityCode(), request.getDistrictCode());
        validateBusinessHours(request.getBusinessHours());

        location.setName(request.getName().trim());
        location.setCode(request.getCode().trim());
        location.setProvinceCode(trimToNull(request.getProvinceCode()));
        location.setCityCode(trimToNull(request.getCityCode()));
        location.setDistrictCode(trimToNull(request.getDistrictCode()));
        location.setAddress(trimToNull(request.getAddress()));
        location.setLat(request.getLat());
        location.setLng(request.getLng());
        location.setPhone(trimToNull(request.getPhone()));
        location.setBusinessHours(LocationConvert.serializeBusinessHours(request.getBusinessHours(), json));
        boolean isStore = LocationType.STORE.name().equals(location.getType());
        location.setPickupEnabled(isStore && Boolean.TRUE.equals(request.getPickupEnabled()));

        try {
            locations.updateById(location);
        } catch (DuplicateKeyException e) {
            throw new BizException(StoreErrorCode.LOCATION_CODE_EXISTS);
        }

        BranchRelation relation = relations.selectByBranchId(id);
        if (relation != null && request.getProductSyncMode() != null) {
            relation.setProductSyncMode(request.getProductSyncMode().name());
            relations.updateById(relation);
        }
        return LocationConvert.toRsp(locations.selectById(id), relation, regionService, json);
    }

    @Override
    @Transactional
    public LocationRspDTO updateStatus(long id, LocationStatusReqDTO request) {
        Location location = requireExisting(id);
        StaffContext.requireLocation(id);

        if (Boolean.TRUE.equals(location.getHqWarehouse()) && request.getStatus() == LocationStatus.DISABLED) {
            throw new BizException(StoreErrorCode.HQ_WAREHOUSE_CANNOT_DISABLE);
        }
        location.setStatus(request.getStatus().name());
        locations.updateById(location);

        BranchRelation relation = relations.selectByBranchId(id);
        return LocationConvert.toRsp(locations.selectById(id), relation, regionService, json);
    }

    private Location requireExisting(long id) {
        Location location = locations.selectById(id);
        if (location == null) {
            throw new BizException(StoreErrorCode.LOCATION_NOT_FOUND);
        }
        return location;
    }

    private void validateRegion(String provinceCode, String cityCode, String districtCode) {
        String p = trimToNull(provinceCode);
        String c = trimToNull(cityCode);
        String d = trimToNull(districtCode);
        if (p == null && c == null && d == null) {
            return;
        }
        if (regionService.resolve(p, c, d).isEmpty()) {
            throw new BizException(StoreErrorCode.REGION_INVALID);
        }
    }

    private void validateBusinessHours(List<BusinessHoursReqDTO> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        Set<Integer> seen = new HashSet<>();
        for (BusinessHoursReqDTO item : items) {
            if (!seen.add(item.getWeekday())) {
                throw new BizException(StoreErrorCode.BUSINESS_HOURS_INVALID);
            }
            if (!item.getClose().isAfter(item.getOpen())) {
                throw new BizException(StoreErrorCode.BUSINESS_HOURS_INVALID);
            }
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
