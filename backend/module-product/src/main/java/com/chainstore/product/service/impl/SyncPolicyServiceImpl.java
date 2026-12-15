package com.chainstore.product.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.product.convert.ProductJsonConvert;
import com.chainstore.product.dto.SyncFieldRspDTO;
import com.chainstore.product.dto.SyncPolicyOverrideRspDTO;
import com.chainstore.product.dto.SyncPolicyRspDTO;
import com.chainstore.product.dto.SyncPolicySaveReqDTO;
import com.chainstore.product.dto.SyncPolicySaveRspDTO;
import com.chainstore.product.enums.BranchField;
import com.chainstore.product.enums.RevokedFieldAction;
import com.chainstore.product.mapper.ProductRelationMapper;
import com.chainstore.product.mapper.SyncPolicyMapper;
import com.chainstore.product.model.ProductRelation;
import com.chainstore.product.model.SyncPolicy;
import com.chainstore.product.service.ProductSyncService;
import com.chainstore.product.service.SyncPolicyService;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SyncPolicyServiceImpl implements SyncPolicyService {

    private final SyncPolicyMapper policies;
    private final SyncPolicyLookup lookup;
    private final ProductRelationMapper relations;
    private final ProductSyncService sync;

    public SyncPolicyServiceImpl(SyncPolicyMapper policies, SyncPolicyLookup lookup, ProductRelationMapper relations,
            ProductSyncService sync) {
        this.policies = policies;
        this.lookup = lookup;
        this.relations = relations;
        this.sync = sync;
    }

    @Override
    public SyncPolicyRspDTO get() {
        SyncPolicyRspDTO dto = new SyncPolicyRspDTO();
        dto.setBranchEditableFields(new ArrayList<>(lookup.editableFields()));
        dto.setAutoDistributeNew(lookup.autoDistributeNew());
        dto.setAvailableFields(Arrays.stream(BranchField.values()).map(f -> new SyncFieldRspDTO(f.key(), f.label())).toList());
        return dto;
    }

    @Override
    @Transactional
    public SyncPolicySaveRspDTO save(SyncPolicySaveReqDTO req) {
        Set<String> fields = checkedFields(req.getBranchEditableFields());
        Set<String> before = lookup.editableFields();
        SyncPolicy policy = lookup.current();
        boolean create = policy == null;
        if (create) {
            policy = new SyncPolicy();
        }
        policy.setBranchEditableFields(ProductJsonConvert.toJson(new ArrayList<>(fields)));
        policy.setAutoDistributeNew(req.getAutoDistributeNew());
        if (create) {
            try {
                policies.insert(policy);
            } catch (DuplicateKeyException e) {
                // 并发首次保存：另一边已建好，改为更新
                SyncPolicy existing = policies.selectCurrent();
                policy.setId(existing.getId());
                policies.updateById(policy);
            }
        } else {
            policies.updateById(policy);
        }

        Set<String> revoked = new LinkedHashSet<>(before);
        revoked.removeAll(fields);
        SyncPolicySaveRspDTO rsp = new SyncPolicySaveRspDTO();
        if (req.getRevokedFieldAction() == RevokedFieldAction.RESTORE_HQ && !revoked.isEmpty()) {
            rsp.setForceTaskId(sync.restoreFields(revoked));
        }
        rsp.setPolicy(get());
        return rsp;
    }

    @Override
    public SyncPolicyOverrideRspDTO overrides(List<String> fields) {
        Set<String> wanted = checkedFields(fields == null ? List.of() : fields);
        Set<Long> locations = new HashSet<>();
        int count = 0;
        for (ProductRelation r : relations.selectOverridden()) {
            boolean hit = BranchCopyWriter.overridden(r).stream().anyMatch(k -> wanted.contains(BranchField.policyKeyOf(k)));
            if (hit) {
                locations.add(r.getLocationId());
                count++;
            }
        }
        return new SyncPolicyOverrideRspDTO(locations.size(), count);
    }

    @Override
    public Set<String> editableFields() {
        return lookup.editableFields();
    }

    @Override
    public boolean autoDistributeNew() {
        return lookup.autoDistributeNew();
    }

    private static Set<String> checkedFields(List<String> fields) {
        Set<String> result = new LinkedHashSet<>();
        for (String field : fields) {
            String key = field.trim();
            if (BranchField.of(key).isEmpty()) {
                throw new BizException(ProductErrorCode.SYNC_FIELD_INVALID, key);
            }
            result.add(key);
        }
        return result;
    }
}
