package com.chainstore.store.api.dto;

/**
 * 一个分店节点（{@code store_branch_relation} + 对应库存点的名称、类型）。
 *
 * @param branchId        分店的库存点 ID
 * @param parentId        上级节点，0 = 直属总部（区域层级预留，第一期都是 0）
 * @param name            库存点名称
 * @param code            库存点编码
 * @param locationType    库存点类型
 * @param locationStatus  库存点状态
 * @param relationType    直营 / 加盟
 * @param productSyncMode 商品同步方式
 * @param status          总分关系状态
 */
public record BranchInfo(
        long branchId,
        long parentId,
        String name,
        String code,
        LocationType locationType,
        LocationStatus locationStatus,
        RelationType relationType,
        ProductSyncMode productSyncMode,
        BranchStatus status) {
}
