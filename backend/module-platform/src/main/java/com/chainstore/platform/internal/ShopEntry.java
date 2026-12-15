package com.chainstore.platform.internal;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * {@code plat_merchant} 的只读投影：只有按 shopCode 解析店铺需要的列。
 * 商户的完整实体与管理功能在 F1（platform-merchant）实现，届时可以把这里并进去。
 */
@TableName("plat_merchant")
public class ShopEntry {

    @TableId
    private Long id;
    private String shopCode;
    private String name;
    private String status;
    @TableLogic
    private Boolean deleted;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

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
