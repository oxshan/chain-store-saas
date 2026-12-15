package com.chainstore.store.model;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 总分关系：总部（商户）↔ 分店。新建门店时同时写入，单店商户也有一条。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("store_branch_relation")
public class BranchRelation extends MerchantEntity {

    private Long branchId;
    private Long parentId;
    private String path;

    /** DIRECT / FRANCHISE */
    private String relationType;

    /** AUTO / MANUAL */
    private String productSyncMode;

    /** ACTIVE / DETACHED */
    private String status;

    private LocalDateTime joinedAt;

    @TableLogic
    private Boolean deleted;
}
