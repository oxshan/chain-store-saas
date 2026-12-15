package com.chainstore.store.service.impl;

import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import com.chainstore.store.api.dto.LocationType;
import com.chainstore.store.convert.LocationConvert;
import com.chainstore.store.internal.LocationMapper;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link StoreLocationApi} 的实现。
 *
 * <p>目前只实现了 F2（员工账号与权限）需要的 {@link #findByIds} 和 {@link #listAll}。
 * {@link #get}、{@link #listActive}、{@link #hqWarehouse}、{@link #stockLocation}、{@link #requireAccessible}
 * 由 F3（门店）实现；在那之前调用会抛 {@link UnsupportedOperationException}。
 */
@Service
public class StoreLocationApiImpl implements StoreLocationApi {

    private final LocationMapper locations;
    private final JsonMapper json;

    public StoreLocationApiImpl(LocationMapper locations, JsonMapper json) {
        this.locations = locations;
        this.json = json;
    }

    @Override
    public List<LocationInfo> findByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return locations.selectByIdsOrderByCode(ids).stream().map(l -> LocationConvert.toInfo(l, json)).toList();
    }

    @Override
    public List<LocationInfo> listAll() {
        return locations.selectAllOrderByCode().stream().map(l -> LocationConvert.toInfo(l, json)).toList();
    }

    /** F3 实现；目前抛 {@link UnsupportedOperationException}。 */
    @Override
    public LocationInfo get(long locationId) {
        throw notYet("get");
    }

    /** F3 实现；目前抛 {@link UnsupportedOperationException}。 */
    @Override
    public List<LocationInfo> listActive(LocationType type) {
        throw notYet("listActive");
    }

    /** F3 实现；目前抛 {@link UnsupportedOperationException}。 */
    @Override
    public Optional<LocationInfo> hqWarehouse() {
        throw notYet("hqWarehouse");
    }

    /** F3 实现；目前抛 {@link UnsupportedOperationException}。 */
    @Override
    public LocationInfo stockLocation(long storeId) {
        throw notYet("stockLocation");
    }

    /** F3 实现；目前抛 {@link UnsupportedOperationException}。 */
    @Override
    public LocationInfo requireAccessible(long locationId) {
        throw notYet("requireAccessible");
    }

    private static UnsupportedOperationException notYet(String method) {
        return new UnsupportedOperationException("StoreLocationApi." + method + " 由 F3（门店）实现，目前尚未提供");
    }
}
