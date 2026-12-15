package com.chainstore.store.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.store.api.StoreErrorCode;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import com.chainstore.store.convert.LocationConvert;
import com.chainstore.store.mapper.LocationMapper;
import com.chainstore.store.model.Location;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** {@link StoreLocationApi} 的实现。 */
@Service
public class StoreLocationApiImpl implements StoreLocationApi {

    private final LocationMapper locations;
    private final MerchantApi merchantApi;
    private final JsonMapper json;

    public StoreLocationApiImpl(LocationMapper locations, MerchantApi merchantApi, JsonMapper json) {
        this.locations = locations;
        this.merchantApi = merchantApi;
        this.json = json;
    }

    @Override
    public LocationInfo get(long locationId) {
        Location location = locations.selectById(locationId);
        if (location == null) {
            throw new BizException(StoreErrorCode.LOCATION_NOT_FOUND);
        }
        return LocationConvert.toInfo(location, json);
    }

    @Override
    public List<LocationInfo> findByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return locations.selectByIdsOrderByCode(ids).stream()
                .map(l -> LocationConvert.toInfo(l, json))
                .toList();
    }

    @Override
    public List<LocationInfo> listAll() {
        return locations.selectAllOrderByCode().stream()
                .map(l -> LocationConvert.toInfo(l, json))
                .toList();
    }

    @Override
    public List<LocationInfo> listActive(LocationType type) {
        String typeStr = type == null ? null : type.name();
        return locations.selectActiveOrderByCode(typeStr).stream()
                .map(l -> LocationConvert.toInfo(l, json))
                .toList();
    }

    @Override
    public Optional<LocationInfo> hqWarehouse() {
        Location hq = locations.selectHqWarehouse();
        return hq == null ? Optional.empty() : Optional.of(LocationConvert.toInfo(hq, json));
    }

    @Override
    public LocationInfo stockLocation(long storeId) {
        LocationInfo store = get(storeId);
        if (store.getType() != LocationType.STORE) {
            throw new BizException(StoreErrorCode.LOCATION_NOT_FOUND);
        }
        if (store.getStatus() != LocationStatus.ACTIVE) {
            throw new BizException(StoreErrorCode.LOCATION_DISABLED);
        }
        long merchantId = MerchantContext.require();
        MerchantInfo merchant = merchantApi.find(merchantId)
                .orElseThrow(() -> new BizException(PlatformErrorCode.MERCHANT_NOT_FOUND));
        if (merchant.inventoryMode() == InventoryMode.SHARED) {
            LocationInfo hq = hqWarehouse()
                    .orElseThrow(() -> new BizException(StoreErrorCode.HQ_WAREHOUSE_MISSING));
            if (hq.getStatus() != LocationStatus.ACTIVE) {
                throw new BizException(StoreErrorCode.LOCATION_DISABLED);
            }
            return hq;
        }
        return store;
    }

    @Override
    public LocationInfo requireAccessible(long locationId) {
        LocationInfo info = get(locationId);
        StaffContext.requireLocation(locationId);
        return info;
    }
}
