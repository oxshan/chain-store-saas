package com.chainstore.product.dto;

import com.chainstore.product.enums.SyncStatus;
import java.time.LocalDateTime;
import lombok.Data;

/** 同步任务里某个商品在某家门店的结果（取该副本当前的同步状态）。 */
@Data
public class SyncTaskResultRspDTO {

    private Long hqProductId;
    private String productTitle;
    private Long locationId;
    /** 门店名称；门店已删除时为空串 */
    private String locationName;
    private SyncStatus syncStatus;
    private Integer syncedVersion;
    /** 失败原因，成功时为 null */
    private String failReason;
    private LocalDateTime lastSyncedAt;
}
