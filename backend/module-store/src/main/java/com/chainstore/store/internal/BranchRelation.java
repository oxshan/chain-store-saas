package com.chainstore.store.internal;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import java.time.LocalDateTime;

/** 总分关系：总部（商户）↔ 分店。新建门店时同时写入，单店商户也有一条。 */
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

    public Long getBranchId() {
        return branchId;
    }

    public void setBranchId(Long branchId) {
        this.branchId = branchId;
    }

    public Long getParentId() {
        return parentId;
    }

    public void setParentId(Long parentId) {
        this.parentId = parentId;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public String getRelationType() {
        return relationType;
    }

    public void setRelationType(String relationType) {
        this.relationType = relationType;
    }

    public String getProductSyncMode() {
        return productSyncMode;
    }

    public void setProductSyncMode(String productSyncMode) {
        this.productSyncMode = productSyncMode;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getJoinedAt() {
        return joinedAt;
    }

    public void setJoinedAt(LocalDateTime joinedAt) {
        this.joinedAt = joinedAt;
    }

    public Boolean getDeleted() {
        return deleted;
    }

    public void setDeleted(Boolean deleted) {
        this.deleted = deleted;
    }
}
