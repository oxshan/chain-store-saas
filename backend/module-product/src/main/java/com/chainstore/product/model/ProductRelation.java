package com.chainstore.product.model;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.product.enums.SyncStatus;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 总部商品 ↔ 门店副本（prd_product_relation，商品层的总分关系）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("prd_product_relation")
public class ProductRelation extends MerchantEntity {

    private Long hqProductId;
    private Long locationId;
    /** 门店副本；还没复制成功时为 0 */
    private Long branchProductId;
    /** 副本已同步到的总部 content_version */
    private Integer syncedVersion;
    private SyncStatus syncStatus;
    /** 门店改过的字段（JSON 数组） */
    private String overriddenFields;
    private LocalDateTime lastSyncedAt;
    /** 同步成功后要清空，所以更新时总是写入 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String failReason;
}
