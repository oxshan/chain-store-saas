package com.chainstore.fulfillment.api;

import java.util.List;
import java.util.Objects;

/**
 * 运费计算（供订单模块下单 / 结算页使用）。
 *
 * <p>调用前必须已在商户上下文里（{@code MerchantContext.callAs(merchantId, ...)}）：模板按当前商户查找，
 * 别的商户的模板一律视为不存在。
 *
 * <h2>计算规则</h2>
 * <ol>
 *   <li>按模板分组，组内件数、重量、商品金额分别相加；行重量 = {@code quantity × weightGrams}（{@code weightGrams} 是单件重量）。</li>
 *   <li>每组按收货省命中规则：命中具体省的规则优先，否则用默认规则。</li>
 *   <li>命中「不配送」规则的组：整组不可配送，返回这些行的下标，不计运费。</li>
 *   <li>满额包邮：门槛 &gt; 0 且组内商品金额合计 ≥ 门槛时该组运费为 0。</li>
 *   <li>首件（首重）内收首费；超出部分每满续件（续重）收一次续费，不足一个续件按一个算（向上取整）。</li>
 *   <li>多个模板的运费直接相加（第一期不做取最高等合并策略）。</li>
 * </ol>
 * 金额一律为分。
 */
public interface FreightApi {

    /**
     * @throws com.chainstore.common.error.BizException 模板不存在（{@link FulfillmentErrorCode#FREIGHT_TEMPLATE_NOT_FOUND}）、
     *                                                   收货省不正确（{@link FulfillmentErrorCode#DELIVERY_REGION_INVALID}）
     */
    FreightQuote calculate(FreightRequest request);

    /**
     * @param provinceCode 收货地址的省编码（6 位，如 {@code 330000}）
     * @param lines        商品行，至少一行
     */
    record FreightRequest(String provinceCode, List<FreightLine> lines) {

        public FreightRequest {
            Objects.requireNonNull(provinceCode, "provinceCode");
            if (lines == null || lines.isEmpty()) {
                throw new IllegalArgumentException("lines 不能为空");
            }
            lines = List.copyOf(lines);
        }
    }

    /**
     * @param templateId 商品绑定的运费模板
     * @param quantity   件数，≥ 1
     * @param weightGrams 单件重量（克），≥ 0；按件计费的模板不使用
     * @param lineAmount 该行商品金额（分），≥ 0，用于满额包邮
     */
    record FreightLine(long templateId, int quantity, long weightGrams, long lineAmount) {

        public FreightLine {
            if (quantity < 1 || weightGrams < 0 || lineAmount < 0) {
                throw new IllegalArgumentException("quantity 须 ≥ 1，weightGrams、lineAmount 须 ≥ 0");
            }
        }
    }

    /**
     * @param freightAmount           总运费（分），不含不可配送的组
     * @param deliverable             是否全部可配送
     * @param undeliverableLineIndexes 不可配送的行在请求里的下标（从 0 开始，升序）
     * @param groups                  按模板分组的明细，顺序同模板在请求里首次出现的顺序
     */
    record FreightQuote(long freightAmount, boolean deliverable, List<Integer> undeliverableLineIndexes,
            List<FreightGroupQuote> groups) {

        public FreightQuote {
            undeliverableLineIndexes = List.copyOf(undeliverableLineIndexes);
            groups = List.copyOf(groups);
        }
    }

    /**
     * @param templateId    模板
     * @param lineIndexes   属于这一组的行下标
     * @param deliverable   是否可配送
     * @param freeShipping  是否满额包邮
     * @param freightAmount 这一组的运费（分）；不可配送或包邮时为 0
     */
    record FreightGroupQuote(long templateId, List<Integer> lineIndexes, boolean deliverable, boolean freeShipping,
            long freightAmount) {

        public FreightGroupQuote {
            lineIndexes = List.copyOf(lineIndexes);
        }
    }
}
