package com.chainstore.member.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.member.model.Member;
import java.time.LocalDateTime;
import java.util.Collection;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 会员。SQL 在 {@code resources/mapper/member/MemberMapper.xml}；商户条件由多租户插件自动加。 */
@Mapper
public interface MemberMapper extends BaseMapper<Member> {

    /** 当前商户里这个顾客的会员；没有为 null。 */
    Member selectByCustomerId(@Param("customerId") long customerId);

    Integer acquireEnrollmentLock(@Param("name") String name);

    Integer releaseEnrollmentLock(@Param("name") String name);

    /** 当前读（FOR SHARE）：读取实际入会记录，不受调用方事务的旧快照影响。 */
    Member selectByCustomerIdForShare(@Param("customerId") long customerId);

    /** 锁住会员行（事务内，FOR UPDATE）：同一会员的积分记账串行化。 */
    Member selectByIdForUpdate(@Param("id") long id);

    /**
     * 会员分页。排序由分页对象携带（白名单在 service 里转成列名）。
     *
     * @param customerIds  只查这些顾客；null 表示不限
     * @param phoneLast4   手机号后四位精确匹配（走 idx_merchant_phone_last4）；null 表示不限
     * @param joinedFrom   入会时间起（含），可为 null
     * @param joinedBefore 入会时间止（不含），可为 null
     */
    IPage<Member> selectMemberPage(IPage<Member> page, @Param("customerIds") Collection<Long> customerIds,
            @Param("phoneLast4") String phoneLast4, @Param("joinedFrom") LocalDateTime joinedFrom,
            @Param("joinedBefore") LocalDateTime joinedBefore);
}
