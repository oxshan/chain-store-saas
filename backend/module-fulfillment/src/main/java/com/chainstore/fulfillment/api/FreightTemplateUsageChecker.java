package com.chainstore.fulfillment.api;

/**
 * 运费模板引用检查的扩展点：删除模板前询问所有实现，被引用（合计 &gt; 0）时拒绝删除。
 *
 * <p>商品模块（F5）实现它，统计绑定了该模板的商品数。没有任何实现时视为没有引用。
 * 调用时已经在模板所属商户的上下文里（{@code MerchantContext}），实现方按普通商户业务查询即可。
 */
public interface FreightTemplateUsageChecker {

    /** 引用该模板的数量（例如商品数）；没有引用返回 0。 */
    long countUsages(long templateId);
}
