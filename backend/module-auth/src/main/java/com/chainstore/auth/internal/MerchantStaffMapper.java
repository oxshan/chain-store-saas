package com.chainstore.auth.internal;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface MerchantStaffMapper extends BaseMapper<MerchantStaff> {

    /**
     * 一个账号在<b>所有商户</b>里的员工身份。登录时还没有商户上下文（要先列出商户让员工选），所以这一条只读查询
     * 显式跳过多租户插件；条件只按已验证身份的 account_id 查，不会带出别人的数据。其余查询都走多租户插件。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT id, merchant_id, account_id, role, all_locations, status, created_at, updated_at, created_by, updated_by, deleted"
            + " FROM auth_merchant_staff WHERE account_id = #{accountId} AND deleted = 0 ORDER BY created_at, id")
    List<MerchantStaff> selectAllMerchantsOfAccount(@Param("accountId") long accountId);

    /** 员工列表（当前商户；多租户插件给 auth_merchant_staff 和子查询里的关联表加商户条件，账号表是平台级的）。 */
    @Select({"<script>",
        "SELECT s.id, s.account_id, s.role, s.all_locations, s.status, s.created_at,",
        "       a.phone, a.name, (a.password_hash IS NOT NULL) AS password_set",
        "FROM auth_merchant_staff s JOIN auth_staff_account a ON a.id = s.account_id",
        "WHERE s.deleted = 0",
        "<if test='f.keyword != null'>AND (a.phone LIKE CONCAT('%', #{f.keyword}, '%') OR a.name LIKE CONCAT('%', #{f.keyword}, '%'))</if>",
        "<if test='f.role != null'>AND s.role = #{f.role}</if>",
        "<if test='f.status != null'>AND s.status = #{f.status}</if>",
        "<if test='f.roles != null'>AND s.role IN <foreach collection='f.roles' item='r' open='(' separator=',' close=')'>#{r}</foreach></if>",
        "<if test='f.locationIds != null'>AND s.id IN (SELECT rel.staff_id FROM auth_staff_location_relation rel WHERE rel.location_id IN",
        "  <foreach collection='f.locationIds' item='l' open='(' separator=',' close=')'>#{l}</foreach>)</if>",
        "</script>"})
    IPage<StaffRow> selectStaffPage(IPage<StaffRow> page, @Param("f") StaffFilter filter);
}
