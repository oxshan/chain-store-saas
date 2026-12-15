package com.chainstore.auth.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 员工可访问的库存点（auth_staff_location_relation，all_locations = 0 时生效）。调整时整组删除重建，不做逻辑删除。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("auth_staff_location_relation")
public class StaffLocationRelation extends MerchantEntity {

    private Long staffId;
    private Long locationId;
}
