package com.chainstore.inventory.api;

import com.chainstore.inventory.api.dto.StockBizType;
import com.chainstore.inventory.api.dto.StockLine;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 库存点的 SKU 库存（{@code inv_sku_stock} + 流水 {@code inv_stock_ledger}）。
 *
 * <p>所有方法要求已在商户上下文里（{@code MerchantContext}）。{@code locationId} 是<b>扣库存的库存点</b>：
 * 由调用方用 {@code store.api.StoreLocationApi#stockLocation(storeId)} 得到（共享库存为总部仓，独立库存为门店），
 * 本模块不做路由，也不校验库存点是否存在 / 停用。
 *
 * <p>没有库存记录的 SKU 一律当作可售 0：查询返回 0，扣减报库存不足，回补时自动建记录。
 *
 * <p><b>幂等</b>：写操作按 {@code (bizType, bizNo, skuId)} 去重（流水表唯一索引兜底）。同一个键已经记过流水的行直接跳过，
 * 以第一次的数量为准、不比较数量；所以同一个 bizNo 的同一个 SKU 只能变动一次。
 */
public interface StockApi {

    /**
     * 查可售数量。只读，不要求事务。
     *
     * @param locationId 库存点
     * @param skuIds     SKU ID，为空时返回空 Map
     * @return 每个入参 SKU 都有一项（去重后）；没有库存记录的为 0
     */
    Map<Long, Integer> available(long locationId, Collection<Long> skuIds);

    /**
     * 下单扣库存（流水类型 {@link StockBizType#ORDER_DEDUCT}）。逐行条件扣减
     * {@code available = available - ? WHERE available >= ?}，同一 SKU 的多行先合并；
     * <b>任一行不足整体失败</b>，异常里列出所有不足的行。
     *
     * <p><b>必须在调用方事务里调用</b>（实现用 {@code Propagation.MANDATORY}），与写订单同一个事务；
     * 失败时异常会把事务标记为回滚，已扣的行随之回滚。不要捕获后继续提交。
     *
     * @param locationId 扣库存的库存点
     * @param lines      至少一行
     * @param bizNo      店铺订单号，≤ 64 字符；幂等见类说明
     * @throws com.chainstore.common.error.BizException {@link InventoryErrorCode#STOCK_NOT_ENOUGH}，
     *         {@code data} 为 {@code List<}{@link com.chainstore.inventory.api.dto.StockShortage StockShortage}{@code >}（按 skuId 升序）
     */
    void deduct(long locationId, List<StockLine> lines, String bizNo);

    /**
     * 回补库存：订单取消（{@link StockBizType#ORDER_CANCEL_RETURN}，bizNo = 店铺订单号）或退款
     * （{@link StockBizType#REFUND_RETURN}，bizNo = 售后单号）。{@code available = available + ?}，
     * 没有库存记录时建一条。同一 SKU 的多行先合并。
     *
     * <p>不校验回补数量是否超过当初扣减的数量，由订单 / 售后模块保证（同一 ITEM 累计退货不超过购买数）。
     * <b>必须在调用方事务里调用</b>（{@code Propagation.MANDATORY}）。
     *
     * @param locationId 当初扣库存的库存点（订单上记录的那个，不要重新路由）
     * @param lines      至少一行
     * @param bizType    只能是 ORDER_CANCEL_RETURN 或 REFUND_RETURN，其他类型抛 {@link IllegalArgumentException}
     * @param bizNo      ≤ 64 字符；幂等见类说明
     */
    void restore(long locationId, List<StockLine> lines, StockBizType bizType, String bizNo);

    /**
     * 为新的可售 SKU 建可售 0 的库存记录；已有记录的不变（不重置为 0）。不写流水。
     * 由本模块实现的 {@code product.api.SellableSkusAddedListener} 调用，商品下发时也可直接调用。
     *
     * <p><b>必须在调用方事务里调用</b>（{@code Propagation.MANDATORY}）。天然幂等。
     *
     * @param locationId 库存点
     * @param skuIds     SKU ID，为空时什么也不做
     */
    void initZero(long locationId, Collection<Long> skuIds);
}
