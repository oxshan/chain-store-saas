package com.chainstore.auth.convert;

import com.chainstore.auth.api.StaffRole;
import com.chainstore.auth.dto.MeMerchantRspDTO;
import com.chainstore.auth.dto.MeStaffRspDTO;
import com.chainstore.auth.dto.MerchantOptionRspDTO;
import com.chainstore.auth.dto.StaffRspDTO;
import com.chainstore.auth.dto.StoreRspDTO;
import com.chainstore.auth.model.MerchantStaff;
import com.chainstore.auth.model.StaffAccount;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.MerchantStatus;
import com.chainstore.store.api.dto.LocationInfo;
import java.util.List;

/** 员工、商户、门店之间的 model / dto 转换。 */
public final class StaffConvert {

    private StaffConvert() {
    }

    public static StoreRspDTO toStore(LocationInfo location) {
        return new StoreRspDTO(location.getId(), location.getName(), location.getCode(), location.getType().name(),
                location.getStatus().name());
    }

    public static MerchantOptionRspDTO toOption(MerchantInfo merchant, StaffRole role, String reason) {
        return new MerchantOptionRspDTO(merchant.id(), merchant.shopCode(), merchant.name(), role, reason == null, reason,
                planExpired(merchant));
    }

    public static MeMerchantRspDTO toMeMerchant(MerchantInfo merchant) {
        return new MeMerchantRspDTO(merchant.id(), merchant.shopCode(), merchant.name(), merchant.businessMode(),
                merchant.inventoryMode(), merchant.status(), merchant.planExpireAt(), planExpired(merchant));
    }

    public static MeStaffRspDTO toMeStaff(long staffId, StaffAccount account, StaffRole role) {
        return new MeStaffRspDTO(staffId, account.getName(), maskPhone(account.getPhone()), role);
    }

    public static StaffRspDTO toStaff(MerchantStaff member, StaffAccount account, List<StoreRspDTO> stores, boolean editable) {
        return new StaffRspDTO(member.getId(), account.getName(), account.getPhone(), member.getRole(),
                Boolean.TRUE.equals(member.getAllLocations()), stores, member.getStatus(), account.getPasswordHash() != null,
                editable, member.getCreatedAt());
    }

    /** 套餐到期：状态正常但已不可用。 */
    public static boolean planExpired(MerchantInfo merchant) {
        return merchant.status() == MerchantStatus.ACTIVE && !merchant.available();
    }

    /** 138****8000：保留前 3 后 4。 */
    public static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return "****";
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
