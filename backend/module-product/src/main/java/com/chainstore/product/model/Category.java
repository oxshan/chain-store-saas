package com.chainstore.product.model;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 商品分类（prd_category，最多两级；总部与门店共用）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("prd_category")
public class Category extends MerchantEntity {

    /** 上级分类，0 = 一级 */
    private Long parentId;
    private String name;
    /** 排序值，小的在前 */
    private Integer sort;
    @TableLogic
    private Boolean deleted;
}
