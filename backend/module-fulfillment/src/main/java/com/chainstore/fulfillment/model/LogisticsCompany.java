package com.chainstore.fulfillment.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 物流公司字典（平台级，只由迁移脚本维护）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ful_logistics_company")
public class LogisticsCompany extends BaseEntity {

    /** 本系统编码 */
    private String code;
    private String name;
    /** 快递 100 公司编码 */
    private String providerCode;
    private Integer sort;
    private Boolean enabled;
}
