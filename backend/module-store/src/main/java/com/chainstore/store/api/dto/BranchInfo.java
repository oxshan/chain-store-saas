package com.chainstore.store.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一个分店节点（{@code store_branch_relation} + 对应库存点的名称、类型）。字段都不为 null。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BranchInfo {

    /** 分店的库存点 ID */
    private Long branchId;

    /** 上级节点，0 = 直属总部（区域层级预留，第一期都是 0） */
    private Long parentId;

    /** 库存点名称 */
    private String name;

    /** 库存点编码 */
    private String code;

    /** 库存点类型 */
    private LocationType locationType;

    /** 库存点状态 */
    private LocationStatus locationStatus;

    /** 直营 / 加盟 */
    private RelationType relationType;

    /** 商品同步方式 */
    private ProductSyncMode productSyncMode;

    /** 总分关系状态 */
    private BranchStatus status;
}
