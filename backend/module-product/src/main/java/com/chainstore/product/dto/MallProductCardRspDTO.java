package com.chainstore.product.dto;

import com.chainstore.product.api.dto.FulfillmentType;
import lombok.Data;

/** C 端商品卡片（某个门店看到的一个商品，不含库存）。 */
@Data
public class MallProductCardRspDTO {

    /** 总部商品 ID：商品链接、购物车用，切换门店不变 */
    private Long hqProductId;
    /** 实际售卖的商品 ID（独立库存为门店副本） */
    private Long productId;
    private Long categoryId;
    private String title;
    private String subtitle;
    /** 主图地址；没有主图或对象存储未启用时为 null */
    private String mainImageUrl;
    /** 在售 SKU 的最低售价（分） */
    private Long minPrice;
    /** 最低售价 SKU 的划线价（分），没有时为 0 */
    private Long minOriginalPrice;
    private FulfillmentType fulfillmentType;
    /** 提前预订时长（分钟），0 = 现货 */
    private Integer presaleLeadMinutes;
}
