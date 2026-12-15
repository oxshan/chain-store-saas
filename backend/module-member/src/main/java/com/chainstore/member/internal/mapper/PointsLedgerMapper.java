package com.chainstore.member.internal.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.member.api.PointsBizType;
import com.chainstore.member.internal.entity.PointsLedger;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 积分流水（只增不改不删）。SQL 在 {@code mapper/member/PointsLedgerMapper.xml}。 */
@Mapper
public interface PointsLedgerMapper extends BaseMapper<PointsLedger> {

    /** 按业务键（uk_merchant_biz）查流水，普通读。 */
    PointsLedger selectByBiz(@Param("bizType") PointsBizType bizType, @Param("bizNo") String bizNo);

    /** 按业务键查流水，当前读（FOR SHARE）：能读到其他事务刚提交的流水。 */
    PointsLedger selectByBizForShare(@Param("bizType") PointsBizType bizType, @Param("bizNo") String bizNo);

    /** 某会员的流水分页（商户后台），排序由分页对象携带。 */
    IPage<PointsLedger> selectPageByMember(IPage<PointsLedger> page, @Param("memberId") long memberId);

    /**
     * 某会员的非 0 积分流水，按 id 倒序（C 端无限滚动）。
     *
     * @param beforeId 只取 id 小于它的；null 表示第一页
     * @param limit    最多取多少条
     */
    List<PointsLedger> selectVisibleByMember(@Param("memberId") long memberId, @Param("beforeId") Long beforeId,
            @Param("limit") int limit);
}
