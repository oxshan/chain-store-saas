package com.chainstore.auth.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.platform.api.MerchantOpened;
import com.chainstore.platform.api.MerchantOpenedListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 员工账号：审核通过时创建老板（F1），按手机号查找或新建账号（F2 员工管理复用）。 */
@Service
public class StaffAccountService implements MerchantOpenedListener {

    private static final String ACTIVE = "ACTIVE";
    private static final String ROLE_OWNER = "OWNER";

    private final StaffAccountMapper accounts;
    private final MerchantStaffMapper staff;

    StaffAccountService(StaffAccountMapper accounts, MerchantStaffMapper staff) {
        this.accounts = accounts;
        this.staff = staff;
    }

    /** 商户开通：在新商户的上下文里创建老板。 */
    @Override
    @Transactional
    public void onMerchantOpened(MerchantOpened event) {
        createOwner(event.ownerPhone(), event.ownerName());
    }

    /**
     * 在当前商户上下文里创建老板（role=OWNER，可访问全部库存点）。
     * 手机号已有员工账号时复用该账号（一个手机号可属于多个商户），否则新建一个未设置密码的账号；
     * 同一商户重复调用返回已有的员工 ID。
     *
     * @return 商户员工 ID（auth_merchant_staff.id）
     */
    long createOwner(String phone, String name) {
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

    /**
     * 按手机号找到员工账号，没有就新建一个未设置密码的账号（账号是平台级的，一个手机号可属于多个商户）。
     * 已有账号时不改它的姓名。不要在长事务里调用：并发新建时靠唯一索引 uk_phone 兜底后重新查。
     *
     * @return 账号 ID
     */
    public long findOrCreateAccount(String phone, String name) {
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

    public StaffAccount findAccount(String phone) {
        return accounts.selectOne(Wrappers.<StaffAccount>lambdaQuery().eq(StaffAccount::getPhone, phone));
    }
}
