package com.chainstore.store.internal;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;

/** 库存点（门店或仓库）。F1 只用到下面这些列；地址、坐标、营业时间等由 F3 补充。 */
@TableName("store_location")
public class Location extends MerchantEntity {

    /** STORE / WAREHOUSE */
    private String type;
    @TableField("is_hq_warehouse")
    private Boolean hqWarehouse;
    private String name;
    private String code;
    private String phone;
    private Boolean pickupEnabled;
    private String status;
    @TableLogic
    private Boolean deleted;

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public Boolean getHqWarehouse() {
        return hqWarehouse;
    }

    public void setHqWarehouse(Boolean hqWarehouse) {
        this.hqWarehouse = hqWarehouse;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public Boolean getPickupEnabled() {
        return pickupEnabled;
    }

    public void setPickupEnabled(Boolean pickupEnabled) {
        this.pickupEnabled = pickupEnabled;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Boolean getDeleted() {
        return deleted;
    }

    public void setDeleted(Boolean deleted) {
        this.deleted = deleted;
    }
}
