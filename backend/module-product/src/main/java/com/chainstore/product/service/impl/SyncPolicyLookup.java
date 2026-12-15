package com.chainstore.product.service.impl;

import com.chainstore.product.convert.ProductJsonConvert;
import com.chainstore.product.enums.BranchField;
import com.chainstore.product.mapper.SyncPolicyMapper;
import com.chainstore.product.model.SyncPolicy;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 读当前商户的同步策略；还没设置过时用默认值（门店可改售价、上下架，不自动下发）。 */
@Component
class SyncPolicyLookup {

    static final List<String> DEFAULT_EDITABLE = List.of(BranchField.PRICE.key(), BranchField.STATUS.key());

    private final SyncPolicyMapper policies;

    SyncPolicyLookup(SyncPolicyMapper policies) {
        this.policies = policies;
    }

    SyncPolicy current() {
        return policies.selectCurrent();
    }

    Set<String> editableFields() {
        SyncPolicy policy = current();
        return new LinkedHashSet<>(policy == null ? DEFAULT_EDITABLE : ProductJsonConvert.toStringList(policy.getBranchEditableFields()));
    }

    boolean autoDistributeNew() {
        SyncPolicy policy = current();
        return policy != null && Boolean.TRUE.equals(policy.getAutoDistributeNew());
    }
}
