package com.chainstore.store.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.store.api.LocationQueryApi;
import com.chainstore.store.api.LocationSummary;
import java.util.Collection;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
class LocationQueryService implements LocationQueryApi {

    private final LocationMapper locations;

    LocationQueryService(LocationMapper locations) {
        this.locations = locations;
    }

    @Override
    public List<LocationSummary> listAll() {
        return locations.selectList(Wrappers.<Location>lambdaQuery().orderByAsc(Location::getCode).orderByAsc(Location::getId))
                .stream().map(LocationQueryService::toSummary).toList();
    }

    @Override
    public List<LocationSummary> findByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return locations.selectList(Wrappers.<Location>lambdaQuery().in(Location::getId, ids)
                        .orderByAsc(Location::getCode).orderByAsc(Location::getId))
                .stream().map(LocationQueryService::toSummary).toList();
    }

    private static LocationSummary toSummary(Location location) {
        return new LocationSummary(location.getId(), location.getName(), location.getCode(), location.getType(), location.getStatus());
    }
}
