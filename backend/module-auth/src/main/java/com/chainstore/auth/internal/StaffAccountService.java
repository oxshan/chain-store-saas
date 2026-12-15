package com.chainstore.auth.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.auth.api.StaffAccountApi;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** F1 用到的最小实现：审核通过时创建老板。登录、员工管理、门店范围权限由 F2 在此基础上扩展。 */
@Service
class StaffAccountService implements StaffAccountApi {

    private static final String ACTIVE = "ACTIVE";
    private static final String ROLE_OWNER = "OWNER";

    private final StaffAccountMapper accounts;
    private final MerchantStaffMapper staff;

    StaffAccountService(StaffAccountMapper accounts, MerchantStaffMapper staff) {
        this.accounts = accounts;
        this.staff = staff;
    }

    @Override
    @Transactional
    public long createOwner(String phone, String name) {
        long accountId = findOrCreateAccount(phone, name);
        MerchantStaff existing = findStaff(accountId);
        if (existing != null) {
            return existing.getId();
        }
        MerchantStaff owner = new MerchantStaff();
        owner.setAccountId(accountId);
        owner.setRole(ROLE_OWNER);
        owner.setAllLocations(true);
        owner.setStatus(ACTIVE);
        try {
            staff.insert(owner);
        } catch (DuplicateKeyException e) {
            // 唯一索引 (merchant_id, account_id) 兜底：并发重复调用时返回先写入的那条
            return findStaff(accountId).getId();
        }
        return owner.getId();
    }

    private MerchantStaff findStaff(long accountId) {
        return staff.selectOne(Wrappers.<MerchantStaff>lambdaQuery().eq(MerchantStaff::getAccountId, accountId));
    }

    private long findOrCreateAccount(String phone, String name) {
        StaffAccount found = findAccount(phone);
        if (found != null) {
            return found.getId();
        }
        StaffAccount account = new StaffAccount();
        account.setPhone(phone);
        account.setName(name);
        account.setStatus(ACTIVE);
        try {
            accounts.insert(account);
        } catch (DuplicateKeyException e) {
            // 唯一索引 phone 兜底
            return findAccount(phone).getId();
        }
        return account.getId();
    }

    private StaffAccount findAccount(String phone) {
        return accounts.selectOne(Wrappers.<StaffAccount>lambdaQuery().eq(StaffAccount::getPhone, phone));
    }
}
