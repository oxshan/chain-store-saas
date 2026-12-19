package com.chainstore.platform.model;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.BaseEntity;
import com.chainstore.platform.enums.EnableStatus;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 套餐：按门店数、商品数限额。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("plat_plan")
public class Plan extends BaseEntity {

    private String name;
    private Integer maxStores;
    private Integer maxProducts;
    private EnableStatus status;
    @TableLogic
    private Boolean deleted;
}
