package com.chainstore.member.convert;

import com.chainstore.auth.api.dto.CustomerBriefDTO;
import com.chainstore.member.dto.MallMemberRspDTO;
import com.chainstore.member.dto.MemberRspDTO;
import com.chainstore.member.model.Member;

/** 会员 model → DTO。 */
public final class MemberConvert {

    private MemberConvert() {
    }

    /** @param customer 顾客概要；账号不存在时为 null（昵称、手机号为 null） */
    public static MemberRspDTO toRsp(Member m, CustomerBriefDTO customer) {
        MemberRspDTO dto = new MemberRspDTO();
        dto.setId(m.getId());
        dto.setCustomerId(m.getCustomerId());
        dto.setNickname(customer == null ? null : customer.getNickname());
        dto.setPhone(customer == null ? null : customer.getMaskedPhone());
        dto.setPointsBalance(m.getPointsBalance());
        dto.setTotalPaidAmount(m.getTotalPaidAmount());
        dto.setOrderCount(m.getOrderCount());
        dto.setJoinedAt(m.getJoinedAt());
        dto.setLastOrderAt(m.getLastOrderAt());
        return dto;
    }

    public static MallMemberRspDTO toMallRsp(Member m) {
        MallMemberRspDTO dto = new MallMemberRspDTO();
        dto.setId(m.getId());
        dto.setPointsBalance(m.getPointsBalance());
        dto.setTotalPaidAmount(m.getTotalPaidAmount());
        dto.setOrderCount(m.getOrderCount());
        dto.setJoinedAt(m.getJoinedAt());
        return dto;
    }
}
