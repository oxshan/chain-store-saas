package com.chainstore.platform.internal;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.BaseEntity;
import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantStatus;
import java.time.LocalDateTime;

/** 商户（平台级表）。 */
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


    public String getShopCode() {
        return shopCode;
    }

    public void setShopCode(String shopCode) {
        this.shopCode = shopCode;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getLogoKey() {
        return logoKey;
    }

    public void setLogoKey(String logoKey) {
        this.logoKey = logoKey;
    }

    public BusinessMode getBusinessMode() {
        return businessMode;
    }

    public void setBusinessMode(BusinessMode businessMode) {
        this.businessMode = businessMode;
    }

    public InventoryMode getInventoryMode() {
        return inventoryMode;
    }

    public void setInventoryMode(InventoryMode inventoryMode) {
        this.inventoryMode = inventoryMode;
    }

    public Boolean getInventoryModeLocked() {
        return inventoryModeLocked;
    }

    public void setInventoryModeLocked(Boolean inventoryModeLocked) {
        this.inventoryModeLocked = inventoryModeLocked;
    }

    public Boolean getExpressEnabled() {
        return expressEnabled;
    }

    public void setExpressEnabled(Boolean expressEnabled) {
        this.expressEnabled = expressEnabled;
    }

    public Boolean getPickupEnabled() {
        return pickupEnabled;
    }

    public void setPickupEnabled(Boolean pickupEnabled) {
        this.pickupEnabled = pickupEnabled;
    }

    public Long getPlanId() {
        return planId;
    }

    public void setPlanId(Long planId) {
        this.planId = planId;
    }

    public LocalDateTime getPlanExpireAt() {
        return planExpireAt;
    }

    public void setPlanExpireAt(LocalDateTime planExpireAt) {
        this.planExpireAt = planExpireAt;
    }

    public MerchantStatus getStatus() {
        return status;
    }

    public void setStatus(MerchantStatus status) {
        this.status = status;
    }

    public String getWxSubMchid() {
        return wxSubMchid;
    }

    public void setWxSubMchid(String wxSubMchid) {
        this.wxSubMchid = wxSubMchid;
    }

    public Long getApplicationId() {
        return applicationId;
    }

    public void setApplicationId(Long applicationId) {
        this.applicationId = applicationId;
    }

    public Boolean getDeleted() {
        return deleted;
    }

    public void setDeleted(Boolean deleted) {
        this.deleted = deleted;
    }
}
