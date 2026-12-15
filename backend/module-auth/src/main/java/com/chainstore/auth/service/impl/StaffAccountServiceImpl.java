package com.chainstore.auth.service.impl;

import com.chainstore.auth.api.StaffRole;
import com.chainstore.auth.enums.StaffStatus;
import com.chainstore.auth.mapper.MerchantStaffMapper;
import com.chainstore.auth.mapper.StaffAccountMapper;
import com.chainstore.auth.model.MerchantStaff;
import com.chainstore.auth.model.StaffAccount;
import com.chainstore.auth.service.StaffAccountService;
import com.chainstore.platform.api.MerchantOpened;
import com.chainstore.platform.api.MerchantOpenedListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 员工账号；同时实现 platform.api 的商户开通扩展点：审核通过时创建老板（F1）。 */
@Service
public class StaffAccountServiceImpl implements StaffAccountService, MerchantOpenedListener {

    private final StaffAccountMapper accounts;
    private final MerchantStaffMapper staff;

    public StaffAccountServiceImpl(StaffAccountMapper accounts, MerchantStaffMapper staff) {
        this.accounts = accounts;
        this.staff = staff;
    }

    /** 商户开通：在新商户的上下文里创建老板。 */
    @Override
    @Transactional
    public void onMerchantOpened(MerchantOpened event) {
        createOwner(event.ownerPhone(), event.ownerName());
    }

    @Override
    public StaffAccount findByPhone(String phone) {
        return accounts.selectByPhone(phone);
    }

    @Override
    public long findOrCreate(String phone, String name) {
        StaffAccount found = accounts.selectByPhone(phone);
        if (found != null) {
            return found.getId();
        }
        StaffAccount account = new StaffAccount();
        account.setPhone(phone);
        account.setName(name);
        account.setStatus(StaffStatus.ACTIVE);
        try {
            accounts.insert(account);
        } catch (DuplicateKeyException e) {
            return accounts.selectByPhone(phone).getId();
        }
        return account.getId();
    }

    @Override
    public long createOwner(String phone, String name) {
        long accountId = findOrCreate(phone, name);
        MerchantStaff existing = staff.selectByAccountId(accountId);
        if (existing != null) {
            return existing.getId();
        }
        MerchantStaff owner = new MerchantStaff();
        owner.setAccountId(accountId);
        owner.setRole(StaffRole.OWNER);
        owner.setAllLocations(true);
        owner.setStatus(StaffStatus.ACTIVE);
        try {
            staff.insert(owner);
        } catch (DuplicateKeyException e) {
            // 唯一索引 (merchant_id, account_id) 兜底：并发重复调用时返回先写入的那条
            return staff.selectByAccountId(accountId).getId();
        }
        return owner.getId();
    }
}
