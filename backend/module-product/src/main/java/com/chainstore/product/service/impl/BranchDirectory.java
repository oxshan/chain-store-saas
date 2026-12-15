package com.chainstore.product.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.store.api.BranchApi;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.BranchInfo;
import com.chainstore.store.api.dto.LocationInfo;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 门店模块（F3）的查询入口。门店模块还没实现这些接口时没有对应的 Bean：需要门店信息的操作返回 149002，不猜测。
 */
@Component
class BranchDirectory {

    private final ObjectProvider<BranchApi> branches;
    private final ObjectProvider<StoreLocationApi> locations;

    BranchDirectory(ObjectProvider<BranchApi> branches, ObjectProvider<StoreLocationApi> locations) {
        this.branches = branches;
        this.locations = locations;
    }

    /** 可以接收下发 / 同步的分店，key = 门店 ID，按编码升序。 */
    Map<Long, BranchInfo> activeBranches() {
        BranchApi api = branches.getIfAvailable();
        if (api == null) {
            throw new BizException(ProductErrorCode.STORE_SERVICE_UNAVAILABLE);
        }
        Map<Long, BranchInfo> result = new LinkedHashMap<>();
        for (BranchInfo branch : api.listActiveBranches()) {
            result.put(branch.getBranchId(), branch);
        }
        return result;
    }

    /** 门店名称（含已停用的）；门店模块不可用时为空 Map。 */
    Map<Long, String> names(Collection<Long> ids) {
        StoreLocationApi api = locations.getIfAvailable();
        Map<Long, String> result = new LinkedHashMap<>();
        if (api == null || ids.isEmpty()) {
            return result;
        }
        for (LocationInfo location : api.findByIds(ids)) {
            result.put(location.getId(), location.getName());
        }
        return result;
    }

    /** 校验当前员工能操作这个门店（店长只能操作本店），不存在或别的商户的按不存在处理。 */
    LocationInfo requireAccessible(long locationId) {
        StoreLocationApi api = locations.getIfAvailable();
        if (api == null) {
            throw new BizException(ProductErrorCode.STORE_SERVICE_UNAVAILABLE);
        }
        return api.requireAccessible(locationId);
    }

    List<BranchInfo> activeBranchList() {
        return List.copyOf(activeBranches().values());
    }
}
