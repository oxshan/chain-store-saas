package com.chainstore.store.api;

import com.chainstore.store.api.dto.BranchInfo;
import com.chainstore.store.api.dto.BranchNode;
import com.chainstore.store.api.dto.BranchStatus;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import java.util.List;

/**
 * 总分关系（总部 ↔ 分店）查询，只读。商品下发 / 同步（F5）、报表汇总用。
 *
 * <p>要求已在商户上下文里（{@code MerchantContext}），没有时抛 {@code MissingMerchantContextException}。
 * 不按员工门店范围过滤：商品下发是总部操作，范围校验由调用方的接口负责。不要求调用方事务。
 */
public interface BranchApi {

    /**
     * 当前商户完整的总分关系树（根是直属总部的节点，即 {@code parentId = 0}），含已停用的库存点和已脱离的关系，
     * 由调用方按需过滤。后台「选择下发门店」用。
     *
     * @return 根节点列表，按编码升序；没有分店时为空列表
     */
    List<BranchNode> tree();

    /**
     * 可以接收商品下发 / 同步的分店（扁平列表，按编码升序）：总分关系 {@link BranchStatus#ACTIVE}、
     * 库存点类型 {@link LocationType#STORE}、库存点 {@link LocationStatus#ACTIVE}。
     * 「自动下发到全部分店」和同步消费者按它取目标，按 {@link BranchInfo#productSyncMode()} 决定是否自动同步。
     *
     * @return 没有时为空列表
     */
    List<BranchInfo> listActiveBranches();
}
