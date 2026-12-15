package com.chainstore.auth.internal;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;

/** 员工可访问的库存点（all_locations = 0 时生效）。调整时整组删除重建，不做逻辑删除。 */
@TableName("auth_staff_location_relation")
public class StaffLocationRelation extends MerchantEntity {

    private Long staffId;
    private Long locationId;

    public Long getStaffId() {
        return staffId;
    }

    public void setStaffId(Long staffId) {
        this.staffId = staffId;
    }

    public Long getLocationId() {
        return locationId;
    }

    public void setLocationId(Long locationId) {
        this.locationId = locationId;
    }
}
