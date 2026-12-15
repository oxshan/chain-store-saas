package com.chainstore.member.service;

import com.chainstore.common.web.CursorPageResult;
import com.chainstore.common.web.CursorQuery;
import com.chainstore.common.web.PageQuery;
import com.chainstore.common.web.PageResult;
import com.chainstore.member.dto.MallMemberRspDTO;
import com.chainstore.member.dto.MallPointsLedgerRspDTO;
import com.chainstore.member.dto.MemberPageReqDTO;
import com.chainstore.member.dto.MemberRspDTO;
import com.chainstore.member.dto.PointsLedgerRspDTO;

/** 会员与积分流水的查询（商户后台、C 端）。别的商户的会员一律"不存在"。 */
public interface MemberService {

    /**
     * 商户后台会员列表（当前商户上下文）。
     *
     * @throws com.chainstore.common.error.BizException {@code 190004} 手机号筛选既不是 11 位也不是 4 位
     */
    PageResult<MemberRspDTO> page(MemberPageReqDTO query);

    /** @throws com.chainstore.common.error.BizException {@code 193001} 会员不存在 */
    MemberRspDTO get(long memberId);

    /** 某会员的积分流水，默认按时间倒序。 */
    PageResult<PointsLedgerRspDTO> ledger(long memberId, PageQuery query);

    /**
     * C 端：顾客在 shopCode 对应商户的会员信息；不是会员时为 null（不自动建）。
     *
     * @throws com.chainstore.common.error.BizException {@code 113001} 店铺不存在；{@code 111001} 店铺暂停营业
     */
    MallMemberRspDTO myMember(String shopCode, long customerId);

    /** C 端：顾客在 shopCode 对应商户的积分明细，按时间倒序；不是会员时为空列表；0 积分的流水不展示。 */
    CursorPageResult<MallPointsLedgerRspDTO> myLedger(String shopCode, long customerId, CursorQuery query);
}
