package com.chainstore.product.enums;

/** 同步任务类型：下发 / 更新同步 / 强制覆盖 / 撤回（总部删除或停止下发，第一期未开放）。 */
public enum SyncTaskType {
    DISTRIBUTE, UPDATE, FORCE_OVERWRITE, WITHDRAW
}
