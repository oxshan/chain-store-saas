package com.chainstore.store.api;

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
 * <p><b>幂等由调用方保证。</b>数据模型里时段只有占用计数、没有按业务单号的占用记录，所以本模块无法按
 * {@code bizNo} 去重：同一个 bizNo 调两次 {@link #reserve} 会占两个名额。订单模块要靠自己的状态条件更新
 * （例如只有把订单从 CREATED 改成 CANCELED 成功的那次才调用 {@link #release}）保证每张店铺单只占用、只释放一次。
 * {@code bizNo} 目前只用于日志排查。（是否增加占用明细表做真正的幂等，已在 issue #27 向架构师确认。）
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
     * 占用一个自提名额（下单时调用）。用条件更新 {@code booked = booked + 1 WHERE booked < capacity} 防超约，
     * 时段的占用行不存在时按规则快照容量后创建。
     *
     * <p><b>必须在调用方事务里调用</b>（实现用 {@code Propagation.MANDATORY}），与扣库存、写订单同一个事务，
     * 下单失败回滚时占用一并回滚。本方法不校验商品的提前预订时长，调用方要先确认 {@code slotStart} 不早于
     * 「现在 + 提前预订时长」。不幂等，见类说明。
     *
     * @param locationId 自提门店
     * @param date       时段日期
     * @param slotStart  时段开始时间，必须与 {@link #listAvailable} 返回的某个 {@link PickupSlot#start()} 一致
     * @param bizNo      业务单号（店铺订单号），用于日志
     * @throws com.chainstore.common.error.BizException {@link StoreErrorCode#LOCATION_NOT_FOUND} 门店不存在；
     *         {@link StoreErrorCode#PICKUP_NOT_ENABLED} 门店已停用或未开启自提；
     *         {@link StoreErrorCode#PICKUP_SLOT_UNAVAILABLE} 不是有效时段（不符合规则、不可预约日期或已过去）；
     *         {@link StoreErrorCode#PICKUP_SLOT_FULL} 时段已约满
     */
    void reserve(long locationId, LocalDate date, LocalTime slotStart, String bizNo);

    /**
     * 释放一个自提名额（订单取消、未取货退款时调用）：{@code booked = booked - 1 WHERE booked > 0}。
     * 占用行不存在或已经是 0 时什么也不做（不抛错）；门店已停用、时段已过去也照常释放。
     *
     * <p><b>必须在调用方事务里调用</b>（{@code Propagation.MANDATORY}）。不幂等，见类说明。
     *
     * @param locationId 自提门店（订单上的 {@code pickup_location_id}）
     * @param date       时段日期
     * @param slotStart  时段开始时间
     * @param bizNo      业务单号（店铺订单号），用于日志
     */
    void release(long locationId, LocalDate date, LocalTime slotStart, String bizNo);
}
