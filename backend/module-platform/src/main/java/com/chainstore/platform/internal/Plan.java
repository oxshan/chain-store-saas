package com.chainstore.platform.internal;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.BaseEntity;

/** 套餐：按门店数、商品数限额。 */
@TableName("plat_plan")
public class Plan extends BaseEntity {

    private String name;
    private Integer maxStores;
    private Integer maxProducts;
    private EnableStatus status;
    @TableLogic
    private Boolean deleted;


    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Integer getMaxStores() {
        return maxStores;
    }

    public void setMaxStores(Integer maxStores) {
        this.maxStores = maxStores;
    }

    public Integer getMaxProducts() {
        return maxProducts;
    }

    public void setMaxProducts(Integer maxProducts) {
        this.maxProducts = maxProducts;
    }

    public EnableStatus getStatus() {
        return status;
    }

    public void setStatus(EnableStatus status) {
        this.status = status;
    }

    public Boolean getDeleted() {
        return deleted;
    }

    public void setDeleted(Boolean deleted) {
        this.deleted = deleted;
    }
}
