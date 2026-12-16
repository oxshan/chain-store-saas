package com.chainstore.fulfillment.api;

import com.chainstore.common.web.PageResult;
import com.chainstore.fulfillment.api.dto.PickupCodeDTO;
import com.chainstore.fulfillment.api.dto.PickupRecordQueryDTO;
import java.util.Optional;

/**
 * 自提核销码跨模块契约（{@code ful_pickup_code}）。
 *
 * <p>所有方法要求调用方已在商户上下文（{@code MerchantContext}）内执行。
 */
public interface PickupCodeApi {

    /**
     * 为自提店铺单幂等生成 12 位随机数字核销码。
     *
     * <p>同一 {@code shopOrderId} 已存在核销码时直接返回原记录；若撞 {@code UK(merchant_id, code)} 自动重试生成。
     */
    PickupCodeDTO createForOrder(long shopOrderId, long locationId);

    /** 按店铺级订单 ID 查询核销码。 */
    Optional<PickupCodeDTO> findByShopOrderId(long shopOrderId);

    /** 按 12 位核销码查询（当前商户内）。 */
    Optional<PickupCodeDTO> findByCode(String code);

    /**
     * 核销自提码。
     *
     * <p><b>必须在调用方事务内调用</b>（实现声明 {@code Propagation.MANDATORY}），加入订单核销事务。
     * 校验门店归属与状态，通过 CAS 更新 {@code UNUSED -> USED}，失败按实时状态抛业务异常。
     */
    PickupCodeDTO verify(String code, long expectedLocationId, long verifiedBy);

    /**
     * 按店铺单作废未核销的核销码（{@code UNUSED -> VOID}）。
     *
     * <p>已作废或不存在时幂等返回；已核销的不误改。
     */
    void voidByShopOrderId(long shopOrderId);

    /** 按门店列表与核销时间范围分页查询已核销记录（按 {@code verified_at DESC, id DESC} 排序）。 */
    PageResult<PickupCodeDTO> listVerifiedRecords(PickupRecordQueryDTO query);
}
