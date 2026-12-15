package com.chainstore.member.service;

import com.chainstore.member.dto.PointsLedgerRspDTO;

/** 商户后台对积分的操作。 */
public interface PointsService {

    /**
     * 手动调整积分（ADJUST）：可正可负，扣减不能超过余额。流水 bizNo 由服务端生成，操作人记在流水和审计日志里。
     *
     * @throws com.chainstore.common.error.BizException {@code 190003} 积分为 0；{@code 192001} 余额不足；{@code 193001} 会员不存在
     */
    PointsLedgerRspDTO adjust(long memberId, int points, String remark);
}
