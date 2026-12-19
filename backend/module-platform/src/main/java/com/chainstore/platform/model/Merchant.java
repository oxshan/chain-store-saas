package com.chainstore.platform.model;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.BaseEntity;
import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantStatus;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 商户（平台级表）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("plat_merchant")
public class Merchant extends BaseEntity {

    private String shopCode;
    private String name;
    private String logoKey;
    private BusinessMode businessMode;
    private InventoryMode inventoryMode;
    private Boolean inventoryModeLocked;
    private Boolean expressEnabled;
    private Boolean pickupEnabled;
    private Long planId;
    private LocalDateTime planExpireAt;
    private MerchantStatus status;
    private String wxSubMchid;
    private Long applicationId;
    @TableLogic
    private Boolean deleted;
}
