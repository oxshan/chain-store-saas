package com.chainstore.store.api;

import com.chainstore.store.api.dto.LocationInfo;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 库存点查询（只读）。门店、仓库的增删改由门店模块自己的后台接口负责。
 *
 * <p>所有方法都要求已在商户上下文里（{@code MerchantContext}），只能查到当前商户的库存点；
 * 没有上下文时抛 {@code MissingMerchantContextException}。别的商户的库存点一律按「不存在」处理。
 * 只读，不要求调用方事务。
 *
 * <p>门店模块只有这一套查询契约（原 F2 草稿里的 {@code LocationQueryApi} / {@code LocationSummary} 已合并进来）。
 */
public interface StoreLocationApi {

    /**
     * 按 ID 取库存点（含已停用的）。
     *
     * @throws com.chainstore.common.error.BizException {@link StoreErrorCode#LOCATION_NOT_FOUND} 不存在、已删除或属于别的商户
     */
    LocationInfo get(long locationId);

    /**
     * 按 ID 批量取库存点（含已停用的），例如订单列表、员工门店范围展示门店名称。
     * 不存在、已删除或属于别的商户的 ID 直接忽略（不抛错），调用方需要校验时比较返回数量。
     *
     * @param ids 库存点 ID，为空时返回空列表
     * @return 按编码升序（同编码按 ID 升序）
     */
    List<LocationInfo> findByIds(Collection<Long> ids);

    /**
     * 当前商户的全部库存点（含已停用的，不含已删除的），按编码升序。员工管理「选择可访问门店」等后台场景用；
     * C 端只该看到营业中的，用 {@link #listActive}。不按员工门店范围过滤。
     *
     * @return 没有时为空列表
     */
    List<LocationInfo> listAll();

    /**
     * 当前商户正常营业（{@link LocationStatus#ACTIVE}）的库存点，按编码升序。
     *
     * @param type 只要某种类型；{@code null} 表示门店和仓库都要
     * @return 没有时为空列表
     */
    List<LocationInfo> listActive(LocationType type);

    /**
     * 共享库存模式的总部仓。独立库存模式、或共享库存模式下还没建总部仓时为空。
     * 已停用的总部仓也会返回，由调用方按 {@link LocationInfo#active()} 判断。
     */
    Optional<LocationInfo> hqWarehouse();

    /**
     * 顾客所选门店对应的<b>扣库存 / 发货的库存点</b>（PRD R4 订单路由）：
     * <ul>
     *   <li>独立库存模式（含单店商户）：就是该门店本身；</li>
     *   <li>共享库存模式：总部仓（门店只是自提点）。</li>
     * </ul>
     * C 端查库存（F10）和下单扣库存（F11）都用它，保证两边路由一致。
     *
     * @param storeId 顾客所选门店（{@link LocationType#STORE}）
     * @return 扣库存的库存点
     * @throws com.chainstore.common.error.BizException {@link StoreErrorCode#LOCATION_NOT_FOUND} 门店不存在、不是门店类型或属于别的商户；
     *         {@link StoreErrorCode#LOCATION_DISABLED} 门店或总部仓已停用；
     *         {@link StoreErrorCode#HQ_WAREHOUSE_MISSING} 共享库存模式下还没有总部仓
     */
    LocationInfo stockLocation(long storeId);

    /**
     * 商户后台：校验当前员工可以操作这个库存点，并返回它。先按 {@link #get} 校验存在，再按当前员工的门店范围
     * （{@code StaffContext}，由账号权限模块 F2 在请求开始时设置）校验。
     *
     * <p>只用于商户后台请求线程；C 端、定时任务、消息消费里没有员工上下文，不要调用。
     * 路径变量里的 {@code storeId} / {@code locationId} 已由 F2 自动校验门店范围，这个方法主要给
     * 请求体里带的库存点 ID 用（例如商品下发的目标门店、手工出入库的库存点）。
     *
     * @throws com.chainstore.common.error.BizException {@link StoreErrorCode#LOCATION_NOT_FOUND} 不存在或属于别的商户（不泄露存在性）；
     *         403（{@code CommonErrorCode.FORBIDDEN}）当前员工不能访问该库存点；
     *         401（{@code CommonErrorCode.UNAUTHORIZED}）不是商户员工请求
     */
    LocationInfo requireAccessible(long locationId);
}
