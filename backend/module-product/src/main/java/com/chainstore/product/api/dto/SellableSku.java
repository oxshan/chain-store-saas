package com.chainstore.product.api.dto;

import com.chainstore.common.error.BizException;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.product.api.SellableSkuApi;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 某个门店实际售卖的 SKU（由 {@link SellableSkuApi#resolve} 解析得到）。独立库存模式是门店副本，
 * 共享库存模式是总部 SKU（此时 {@code productId = hqProductId}、{@code skuId = hqSkuId}）。
 * 下单、计价、写快照、扣库存都用它；订单 ITEM 的 {@code product_id / sku_id} 存实际售卖的，{@code hq_*} 存总部的。
 *
 * <p>除 {@code freightTemplateId} 和缺失的 {@code spec} 外字段都不为 null。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SellableSku {

    /** 实际售卖的商品 ID */
    private Long productId;

    /** 实际售卖的 SKU ID；库存按它记账（{@code inv_sku_stock.sku_id}） */
    private Long skuId;

    /** 总部商品 ID（营销范围、统计、购物车用） */
    private Long hqProductId;

    /** 总部 SKU ID */
    private Long hqSkuId;

    /** 分类 ID（分类属于商户，总部与副本共用） */
    private Long categoryId;

    /** 商品标题（门店改过的话是门店的） */
    private String title;

    /** 规格展示文字，如「6寸 / 海盐橘子」；无规格维度时为空串 */
    private String specText;

    /** 实际售卖 SKU 的规格名值，展示顺序以 specText 为准。无维度为空映射，仅有展示文字时为 null。 */
    private Map<String, String> spec;

    /** 商品主图在 public 桶里的 key；转 URL 用 {@code ObjectStorage} */
    private String imageKey;

    /** 售价（分），门店改价后是门店价 */
    private Long price;

    /** 划线价（分），没有时为 0 */
    private Long originalPrice;

    /** 履约方式 */
    private FulfillmentType fulfillmentType;

    /** 提前预订时长（分钟），0 = 现货 */
    private Integer presaleLeadMinutes;

    /** 是否支持七天无理由 */
    private Boolean sevenDayReturn;

    /** 运费模板 ID；仅自提商品可为 null */
    private Long freightTemplateId;

    /** 单件重量（克），≥ 0 */
    private Integer weightGrams;

    /** 当前能否购买：总部商品上架 且 副本上架（门店自己的上下架）且 SKU 为 ACTIVE；总部下架时副本一律为 false */
    private Boolean onSale;

    /** 加购项定义，没有时为空列表 */
    @Builder.Default
    private List<ProductOption> options = new ArrayList<>();

    /** 下单写快照时使用。仅有展示文字的旧数据可继续展示，但不能据此生成规格快照。 */
    public Map<String, String> requireSpec() {
        if (spec == null) {
            throw new BizException(ProductErrorCode.PRODUCT_UNAVAILABLE);
        }
        return spec;
    }
}
