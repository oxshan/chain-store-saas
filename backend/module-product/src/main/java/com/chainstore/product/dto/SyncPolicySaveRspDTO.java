package com.chainstore.product.dto;

import lombok.Data;

/** 保存同步策略的结果。 */
@Data
public class SyncPolicySaveRspDTO {

    private SyncPolicyRspDTO policy;
    /** 选择「全部恢复总部值」时生成的强制覆盖任务；没有时为 null */
    private Long forceTaskId;
}
