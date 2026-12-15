package com.chainstore.inventory.service.impl;

import com.chainstore.common.security.StaffContext;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 门店库存点访问校验与名称补全。
 *
 * <p>通过 {@link ObjectProvider} 注入 {@link StoreLocationApi}，兼容 F3 并行开发尚未提供完整实现时的降级：
 * 有完整实现时直接走 {@link StoreLocationApi#requireAccessible(long)}；尚未实现（Bean 缺失或抛
 * {@link UnsupportedOperationException}）时降级为 {@link StaffContext#requireLocation(long)} 校验员工门店范围。
 */
@Component
class LocationAccessHelper {

    private final ObjectProvider<StoreLocationApi> storeLocationApiProvider;

    LocationAccessHelper(ObjectProvider<StoreLocationApi> storeLocationApiProvider) {
        this.storeLocationApiProvider = storeLocationApiProvider;
    }

    void requireAccessible(long locationId) {
        StoreLocationApi api = storeLocationApiProvider.getIfAvailable();
        if (api != null) {
            try {
                api.requireAccessible(locationId);
                return;
            } catch (UnsupportedOperationException ignored) {
                // F3 尚未实现 requireAccessible 时降级走 StaffContext 门店范围校验
            }
        }
        StaffContext.requireLocation(locationId);
    }

    Map<Long, String> resolveNames(Collection<Long> locationIds) {
        if (locationIds == null || locationIds.isEmpty()) {
            return Map.of();
        }
        StoreLocationApi api = storeLocationApiProvider.getIfAvailable();
        if (api == null) {
            return Map.of();
        }
        try {
            List<LocationInfo> infos = api.findByIds(locationIds);
            Map<Long, String> result = new LinkedHashMap<>(infos.size());
            for (LocationInfo info : infos) {
                result.put(info.getId(), info.getName());
            }
            return result;
        } catch (UnsupportedOperationException ignored) {
            return Map.of();
        }
    }
}
