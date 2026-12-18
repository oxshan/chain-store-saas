package com.chainstore.member.mapper;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 会员统计查询。SQL 在 {@code resources/mapper/member/MemberStatsMapper.xml}；商户条件由多租户插件自动加。 */
@Mapper
public interface MemberStatsMapper {

    /** 统计当前商户在 {@code [startInclusive, endExclusive)} 区间内入会（{@code joined_at}）的新增会员数。 */
    long countNewMembers(
            @Param("startInclusive") LocalDateTime startInclusive,
            @Param("endExclusive") LocalDateTime endExclusive);
}
