package com.chainstore.store.internal;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import java.math.BigDecimal;

/** 库存点（门店或仓库）。地址、坐标、营业时间由 F3 写入；F2 的 StoreLocationApi 查询需要读出来。 */
@TableName("store_location")
public class Location extends MerchantEntity {

    /** STORE / WAREHOUSE */
    private String type;
    @TableField("is_hq_warehouse")
    private Boolean hqWarehouse;
    private String name;
    private String code;
    private String phone;
    private String provinceCode;
    private String cityCode;
    private String districtCode;
    private String address;
    private BigDecimal lat;
    private BigDecimal lng;
    /** JSON：[{"weekday":1,"open":"09:00","close":"21:00"}]；未设置为 null */
    private String businessHours;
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

    public String getProvinceCode() {
        return provinceCode;
    }

    public void setProvinceCode(String provinceCode) {
        this.provinceCode = provinceCode;
    }

    public String getCityCode() {
        return cityCode;
    }

    public void setCityCode(String cityCode) {
        this.cityCode = cityCode;
    }

    public String getDistrictCode() {
        return districtCode;
    }

    public void setDistrictCode(String districtCode) {
        this.districtCode = districtCode;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public BigDecimal getLat() {
        return lat;
    }

    public void setLat(BigDecimal lat) {
        this.lat = lat;
    }

    public BigDecimal getLng() {
        return lng;
    }

    public void setLng(BigDecimal lng) {
        this.lng = lng;
    }

    public String getBusinessHours() {
        return businessHours;
    }

    public void setBusinessHours(String businessHours) {
        this.businessHours = businessHours;
    }
}
