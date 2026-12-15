package com.chainstore.store.api;

import com.chainstore.store.api.dto.PickupSlot;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * 门店自提时段：按规则（{@code store_pickup_slot_rule}）生成时段，排除不可预约日期（{@code store_pickup_blackout}），
 * 用占用计数（{@code store_pickup_slot_booking}）防超约。
 *
 * <p>所有方法要求已在商户上下文里（{@code MerchantContext}）；别的商户的门店按「不存在」处理。
 *
 * <p><b>按 bizNo 幂等。</b>每次占用写一条预约记录（{@code store_pickup_slot_reservation}，{@code UK(merchant_id, biz_no)}，
 * 状态 RESERVED / RELEASED），{@code bizNo} 是店铺订单号，一张店铺单最多占用一个时段：
 * 重复 {@link #reserve} 不会多占名额，重复 {@link #release} 不会多释放。
 */
public interface PickupSlotApi {

    /**
     * 列出门店从 {@code earliest} 起 {@code days} 天内的自提时段，C 端选择取货时间用。只读，不要求事务。
     *
     * <ul>
     *   <li>只返回开始时间 ≥ {@code earliest} 的时段；调用方传入「现在 + 商品的提前预订时长」，预售商品就看不到太早的时段。</li>
     *   <li>日期范围：{@code earliest} 当天起连续 {@code days} 天，跳过不可预约日期和规则不覆盖的星期。</li>
     *   <li>约满的时段也返回（{@code remaining = 0}），方便 C 端置灰展示。</li>
     *   <li>门店未开启自提、已停用或没有时段规则时返回空列表（不抛错），C 端据此提示「暂无可预约时间」。</li>
     * </ul>
     *
     * @param locationId 自提门店（共享库存模式下也是顾客选的门店，不是总部仓）
     * @param earliest   最早可取货时刻（Asia/Shanghai）
     * @param days       天数，1–30
     * @return 按日期、开始时间升序
     * @throws com.chainstore.common.error.BizException {@link StoreErrorCode#LOCATION_NOT_FOUND} 门店不存在或属于别的商户
     */
    List<PickupSlot> listAvailable(long locationId, LocalDateTime earliest, int days);

    /**
     * 占用一个自提名额（下单时调用）。
     *
     * <ul>
     *   <li>该 bizNo 已有 RESERVED 记录：直接返回，不再占名额，也不比较门店和时段（以第一次为准）。</li>
     *   <li>否则：校验时段有效 → 插入 RESERVED 记录 → 条件更新 {@code booked = booked + 1 WHERE booked < capacity}
     *       （时段的占用行不存在时按规则快照容量后创建），更新不到即约满。</li>
     *   <li>该 bizNo 已是 RELEASED（订单已取消 / 退款）：不能再次占用，抛 {@link StoreErrorCode#PICKUP_SLOT_UNAVAILABLE}。</li>
     * </ul>
     *
     * <p><b>必须在调用方事务里调用</b>（实现用 {@code Propagation.MANDATORY}），与扣库存、写订单同一个事务，
     * 下单失败回滚时预约记录和占用一并回滚。本方法不校验商品的提前预订时长，调用方要先确认 {@code slotStart}
     * 不早于「现在 + 提前预订时长」。
     *
     * @param locationId 自提门店（共享库存模式下是顾客选的门店，即订单的 {@code pickup_location_id}，不是总部仓）
     * @param date       时段日期
     * @param slotStart  时段开始时间，必须与 {@link #listAvailable} 返回的某个 {@link PickupSlot#start()} 一致
     * @param bizNo      店铺订单号，≤ 64 字符；幂等键
     * @throws com.chainstore.common.error.BizException {@link StoreErrorCode#LOCATION_NOT_FOUND} 门店不存在或属于别的商户；
     *         {@link StoreErrorCode#PICKUP_NOT_ENABLED} 门店已停用或未开启自提；
     *         {@link StoreErrorCode#PICKUP_SLOT_UNAVAILABLE} 不是有效时段（不符合规则、不可预约日期或已过去），或该 bizNo 已释放；
     *         {@link StoreErrorCode#PICKUP_SLOT_FULL} 时段已约满
     */
    void reserve(long locationId, LocalDate date, LocalTime slotStart, String bizNo);

    /**
     * 释放该 bizNo 占用的名额（订单取消、未取货的店铺单全部退款时调用）：只有记录为 RESERVED 时才改成 RELEASED，
     * 并 {@code booked = booked - 1 WHERE booked > 0}。记录已是 RELEASED 或不存在（例如快递订单、从未占用）时什么也不做，
     * 不抛错；门店已停用、时段已过去也照常释放。
     *
     * <p><b>必须在调用方事务里调用</b>（{@code Propagation.MANDATORY}）。
     *
     * @param bizNo 店铺订单号；幂等键。门店和时段从预约记录里取，调用方不用再传
     */
    void release(String bizNo);
}
