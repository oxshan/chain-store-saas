package com.chainstore.order.mapper;

import com.chainstore.order.bo.MerchantDashboardPendingCountsBO;
import com.chainstore.order.bo.MerchantDashboardScopeQueryBO;
import com.chainstore.order.bo.MerchantDashboardStoreOrderStatBO;
import com.chainstore.order.bo.MerchantDashboardTodaySummaryBO;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 商户后台概况首页实时聚合查询（仅查 {@code ord_order} SHOP 级与 {@code ord_after_sale}）。
 * SQL 在 {@code resources/mapper/order/MerchantDashboardMapper.xml}；商户条件由多租户插件自动注入。
 */
@Mapper
public interface MerchantDashboardMapper {

    /** 汇总待发货（快递 PAID）、待自提（自提 PAID，含超期）、超期未取（按当前业务时间实时判定）。 */
    MerchantDashboardPendingCountsBO selectShopPendingCounts(@Param("query") MerchantDashboardScopeQueryBO query);

    /** 统计售后待审核数量（与 {@code AfterSaleQueryMapper} 的 {@code status = PENDING_REVIEW} 口径一致）。 */
    long countPendingReviewAfterSales(@Param("locationIds") Collection<Long> locationIds);

    /** 汇总当日支付成功的 SHOP 单数与实付金额之和（含 CLOSED，不含 CREATED/CANCELED）。 */
    MerchantDashboardTodaySummaryBO selectShopTodayPaidSummary(@Param("query") MerchantDashboardScopeQueryBO query);

    /** 按门店 / 库存点分组统计当日支付成功的 SHOP 单数与实付金额之和。 */
    List<MerchantDashboardStoreOrderStatBO> selectShopTodayStoreOrders(
            @Param("query") MerchantDashboardScopeQueryBO query);
}
