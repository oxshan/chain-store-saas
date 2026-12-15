package com.chainstore.fulfillment.internal.logistics;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.BaseEntity;

/** 物流公司字典（平台级，只由迁移脚本维护）。 */
@TableName("ful_logistics_company")
public class LogisticsCompany extends BaseEntity {

    /** 本系统编码 */
    private String code;
    private String name;
    /** 快递 100 公司编码 */
    private String providerCode;
    private Integer sort;
    private Boolean enabled;

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getProviderCode() {
        return providerCode;
    }

    public void setProviderCode(String providerCode) {
        this.providerCode = providerCode;
    }

    public Integer getSort() {
        return sort;
    }

    public void setSort(Integer sort) {
        this.sort = sort;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }
}
