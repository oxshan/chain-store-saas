package com.chainstore.member.api;

/** 积分流水的业务类型（{@code mbr_points_ledger.biz_type}）。 */
public enum PointsBizType {
    /** 支付成功发放 */
    EARN,
    /** 下单抵扣 */
    USE,
    /** 取消 / 退款退回抵扣 */
    USE_RETURN,
    /** 退款撤回已发放 */
    EARN_REVOKE,
    /** 商户手动调整 */
    ADJUST
}
