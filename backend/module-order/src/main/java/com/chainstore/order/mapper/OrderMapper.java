package com.chainstore.order.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.order.api.dto.OrderStatus;
import com.chainstore.order.bo.MerchantOrderQueryBO;
import com.chainstore.order.enums.MallOrderTab;
import com.chainstore.order.model.Order;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface OrderMapper {

    int updateShopReverseStatus(@Param("order") Order order, @Param("now") LocalDateTime now);

    int updateItemReverseStatus(@Param("order") Order order, @Param("now") LocalDateTime now);

    int insertPayOrder(Order order);

    int insertShopOrder(Order order);

    int insertItemOrder(Order order);

    Order selectPayOrderById(@Param("id") long id);

    Order selectPayOrderByIdForUpdate(@Param("id") long id);

    Order selectShopOrderById(@Param("id") long id, @Param("locationId") long locationId);

    Order selectShopOrderByIdOnly(@Param("id") long id);

    Order selectShopOrderByIdForUpdate(@Param("id") long id);

    List<Order> selectShopOrdersByIds(@Param("ids") Collection<Long> ids);

    Order selectItemOrderById(@Param("id") long id, @Param("locationId") long locationId);

    List<Order> selectShopOrdersByPayId(@Param("payId") long payId);

    List<Order> selectItemsByShopId(@Param("shopId") long shopId, @Param("locationId") long locationId);

    List<Order> selectItemsByShopIdForUpdate(@Param("shopId") long shopId, @Param("locationId") long locationId);

    List<Order> selectItemsByShopIds(@Param("shopIds") Collection<Long> shopIds);

    int updatePayStatus(@Param("order") Order order, @Param("expectedStatus") OrderStatus expectedStatus);

    int updateShopStatus(@Param("order") Order order, @Param("expectedStatus") OrderStatus expectedStatus);

    int updateItemStatus(@Param("order") Order order, @Param("expectedStatus") OrderStatus expectedStatus);

    int updatePayFulfillment(@Param("order") Order order, @Param("expectedStatus") OrderStatus expectedStatus);

    int updateShopFulfillment(@Param("order") Order order, @Param("expectedStatus") OrderStatus expectedStatus);

    int updateItemFulfillment(@Param("order") Order order, @Param("expectedStatus") OrderStatus expectedStatus);

    IPage<Order> selectShopOrdersPage(IPage<Order> page, @Param("query") MerchantOrderQueryBO query);

    List<Order> selectShopOrdersForMall(
            @Param("customerId") long customerId,
            @Param("tab") MallOrderTab tab,
            @Param("cursorId") Long cursorId,
            @Param("limit") int limit);

    int updateShopSellerRemark(@Param("order") Order order);

    int updateShopVisible(@Param("order") Order order);

    int updatePayComplete(@Param("order") Order order, @Param("expectedStatus") OrderStatus expectedStatus);

    int updateShopComplete(@Param("order") Order order, @Param("expectedStatus") OrderStatus expectedStatus);

    int updateItemComplete(@Param("order") Order order, @Param("expectedStatus") OrderStatus expectedStatus);

    List<Order> selectShopOverduePickupCandidates(
            @Param("cutoffDate") LocalDate cutoffDate,
            @Param("nowTime") LocalTime nowTime,
            @Param("limit") int limit);

    int updateShopStatusEx(@Param("order") Order order, @Param("expectedStatus") OrderStatus expectedStatus);

    /** 定时兜底扫描全平台到期未支付 PAY 单（只读），逐笔切入 MerchantContext 后执行取消。 */
    @InterceptorIgnore(tenantLine = "true")
    List<Order> selectPayExpiredUnpaidAcrossMerchants(
            @Param("now") LocalDateTime now, @Param("limit") int limit);

    /** 定时兜底扫描全平台到期已发货 SHOP 单（只读），逐笔切入 MerchantContext 后自动确认收货。 */
    @InterceptorIgnore(tenantLine = "true")
    List<Order> selectShopExpiredShippedAcrossMerchants(
            @Param("now") LocalDateTime now, @Param("limit") int limit);

    /** 定时兜底扫描全平台售后期到期已收货 SHOP 单（只读），逐笔切入 MerchantContext 后自动完结。 */
    @InterceptorIgnore(tenantLine = "true")
    List<Order> selectShopExpiredReceivedAcrossMerchants(
            @Param("now") LocalDateTime now, @Param("limit") int limit);

    /** 定时兜底扫描存在超期未自提候选单的商户列表（只读），逐商户切入 MerchantContext 后批量标记。 */
    @InterceptorIgnore(tenantLine = "true")
    List<Long> selectShopPickupOverdueCandidateMerchantIdsAcrossMerchants(
            @Param("today") LocalDate today, @Param("limit") int limit);
}
