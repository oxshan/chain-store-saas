package com.chainstore.auth.service.impl;

import com.chainstore.auth.enums.Permission;
import com.chainstore.auth.enums.StaffStatus;
import com.chainstore.auth.mapper.MerchantStaffMapper;
import com.chainstore.auth.mapper.StaffAccountMapper;
import com.chainstore.auth.mapper.StaffLocationRelationMapper;
import com.chainstore.auth.model.MerchantStaff;
import com.chainstore.auth.model.StaffAccount;
import com.chainstore.auth.service.StaffAccessService;
import com.chainstore.common.security.StaffAccess;
import java.util.HashSet;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class StaffAccessServiceImpl implements StaffAccessService {

    private final MerchantStaffMapper staff;
    private final StaffAccountMapper accounts;
    private final StaffLocationRelationMapper relations;

    public StaffAccessServiceImpl(MerchantStaffMapper staff, StaffAccountMapper accounts, StaffLocationRelationMapper relations) {
        this.staff = staff;
        this.accounts = accounts;
        this.relations = relations;
    }

    @Override
    public StaffAccess load(long staffId) {
        MerchantStaff member = staff.selectById(staffId);
        if (member == null || member.getStatus() != StaffStatus.ACTIVE) {
            return null;
        }
        StaffAccount account = accounts.selectById(member.getAccountId());
        if (account == null || account.getStatus() != StaffStatus.ACTIVE) {
            return null;
        }
        boolean all = Boolean.TRUE.equals(member.getAllLocations());
        return new StaffAccess(member.getId(), member.getAccountId(), member.getRole().name(), all,
                all ? Set.of() : locationIdsOf(member.getId()), Permission.codesOf(member.getRole()));
    }

    @Override
    public Set<Long> locationIdsOf(long staffId) {
        return new HashSet<>(relations.selectLocationIdsByStaffId(staffId));
    }
}
