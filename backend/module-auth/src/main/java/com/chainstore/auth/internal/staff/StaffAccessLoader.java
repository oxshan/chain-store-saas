package com.chainstore.auth.internal.staff;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.auth.api.StaffRole;
import com.chainstore.auth.internal.MerchantStaff;
import com.chainstore.auth.internal.MerchantStaffMapper;
import com.chainstore.auth.internal.StaffAccount;
import com.chainstore.auth.internal.StaffAccountMapper;
import com.chainstore.auth.internal.StaffLocationRelation;
import com.chainstore.auth.internal.StaffLocationRelationMapper;
import com.chainstore.common.security.StaffAccess;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 按员工 ID 加载当前商户上下文里的实时权限。 */
@Component
class StaffAccessLoader {

    static final String ACTIVE = "ACTIVE";

    private final MerchantStaffMapper staff;
    private final StaffAccountMapper accounts;
    private final StaffLocationRelationMapper relations;

    StaffAccessLoader(MerchantStaffMapper staff, StaffAccountMapper accounts, StaffLocationRelationMapper relations) {
        this.staff = staff;
        this.accounts = accounts;
        this.relations = relations;
    }

    /** 员工不存在（含属于别的商户）、员工或账号已停用时返回 null。 */
    StaffAccess load(long staffId) {
        MerchantStaff member = staff.selectById(staffId);
        if (member == null || !ACTIVE.equals(member.getStatus())) {
            return null;
        }
        StaffAccount account = accounts.selectById(member.getAccountId());
        if (account == null || !ACTIVE.equals(account.getStatus())) {
            return null;
        }
        return toAccess(member);
    }

    StaffAccess toAccess(MerchantStaff member) {
        StaffRole role = StaffRole.valueOf(member.getRole());
        boolean all = Boolean.TRUE.equals(member.getAllLocations());
        return new StaffAccess(member.getId(), member.getAccountId(), role.name(), all,
                all ? Set.of() : locationIdsOf(member.getId()), Permission.codesOf(role));
    }

    Set<Long> locationIdsOf(long staffId) {
        return relations.selectList(Wrappers.<StaffLocationRelation>lambdaQuery().eq(StaffLocationRelation::getStaffId, staffId))
                .stream().map(StaffLocationRelation::getLocationId).collect(Collectors.toSet());
    }
}
