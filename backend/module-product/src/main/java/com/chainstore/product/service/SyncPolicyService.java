package com.chainstore.product.service;

import com.chainstore.product.dto.SyncPolicyOverrideRspDTO;
import com.chainstore.product.dto.SyncPolicyRspDTO;
import com.chainstore.product.dto.SyncPolicySaveReqDTO;
import com.chainstore.product.dto.SyncPolicySaveRspDTO;
import java.util.List;
import java.util.Set;

/** 商品同步字段策略（每商户一份）。 */
public interface SyncPolicyService {

    SyncPolicyRspDTO get();

    /** 收紧策略且选择「全部恢复总部值」时生成强制覆盖任务。 */
    SyncPolicySaveRspDTO save(SyncPolicySaveReqDTO req);

    /** 门店改过这些字段的情况（确认弹窗用）。 */
    SyncPolicyOverrideRspDTO overrides(List<String> fields);

    /** 门店可改字段（没设置过时为默认的 price、status）。 */
    Set<String> editableFields();

    boolean autoDistributeNew();
}
