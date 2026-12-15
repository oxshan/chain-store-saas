package com.chainstore.product.model;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.product.api.dto.FulfillmentType;
import com.chainstore.product.enums.OwnerType;
import com.chainstore.product.enums.ProductStatus;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 商品（prd_product）：总部商品（HQ）和门店副本（BRANCH）同表存储。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("prd_product")
public class Product extends MerchantEntity {

    private OwnerType ownerType;
    /** HQ 为 0；BRANCH 为所属分店 */
    private Long locationId;
    /** BRANCH 指向总部商品；HQ 为 0 */
    private Long sourceProductId;
    private Long categoryId;
    private String title;
    private String subtitle;
    private String mainImageKey;
    /** 轮播图 key 的 JSON 数组 */
    private String imageKeys;
    private String detailHtml;
    private FulfillmentType fulfillmentType;
    private Integer presaleLeadMinutes;
    private Boolean sevenDayReturn;
    /** 仅自提商品可为 null；改成仅自提时要能清空，所以更新时总是写入 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long freightTemplateId;
    private ProductStatus status;
    private Integer sort;
    /** HQ：每次内容变更 +1 */
    private Integer contentVersion;
    @TableLogic
    private Boolean deleted;

    /** 总部商品 ID：总部商品是自己，副本是来源商品。 */
    public long hqProductId() {
        return ownerType == OwnerType.HQ ? getId() : sourceProductId;
    }
}
