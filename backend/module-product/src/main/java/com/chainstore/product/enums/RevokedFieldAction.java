package com.chainstore.product.enums;

/** 收紧同步策略（取消门店某字段的修改权限）时，门店已改过的值怎么处理（PRD 4.1）。 */
public enum RevokedFieldAction {
    /** 保留门店现值，仅禁止继续修改（默认） */
    KEEP,
    /** 全部恢复总部值：生成 FORCE_OVERWRITE 同步任务 */
    RESTORE_HQ
}
