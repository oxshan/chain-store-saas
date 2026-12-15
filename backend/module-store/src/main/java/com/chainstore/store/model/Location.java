package com.chainstore.store.model;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import java.math.BigDecimal;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 库存点（门店或仓库）。 */
@Data
@EqualsAndHashCode(callSuper = true)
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
}
