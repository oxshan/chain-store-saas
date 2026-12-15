package com.chainstore.auth.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.auth.model.MerchantStaff;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MerchantStaffMapper extends BaseMapper<MerchantStaff> {

    /**
     * 一个账号在<b>所有商户</b>里的员工身份，按加入时间排序。登录时还没有商户上下文（要先列出商户让员工选），
     * 所以这一条只读查询显式跳过多租户插件；只按已验证身份的 account_id 查，不会带出别人的数据。其余查询都走多租户插件。
     */
    @InterceptorIgnore(tenantLine = "true")
    List<MerchantStaff> selectAllMerchantsOfAccount(@Param("accountId") long accountId);

    /** 当前商户里这个账号的员工身份；没有返回 null。 */
    MerchantStaff selectByAccountId(@Param("accountId") long accountId);

    /**
     * 当前商户的员工列表（分页）。为 null 的条件不生效。
     *
     * @param keyword     手机号或姓名，已转义 LIKE 通配符
     * @param roles       只看这些角色（店长只能看店员）
     * @param locationIds 只看分配了这些门店之一的员工；非 null 时必须非空
     */
    IPage<MerchantStaff> selectStaffPage(IPage<MerchantStaff> page,
            @Param("keyword") String keyword,
            @Param("role") String role,
            @Param("status") String status,
            @Param("roles") List<String> roles,
            @Param("locationIds") List<Long> locationIds);
}
