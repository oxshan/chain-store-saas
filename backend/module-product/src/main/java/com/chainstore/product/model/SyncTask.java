package com.chainstore.product.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.product.enums.SyncTaskStatus;
import com.chainstore.product.enums.SyncTaskType;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 同步任务（prd_sync_task）：一次下发或一次更新同步。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("prd_sync_task")
public class SyncTask extends MerchantEntity {

    private SyncTaskType taskType;
    /** JSON 数组 */
    private String hqProductIds;
    /** JSON 数组 */
    private String locationIds;
    private SyncTaskStatus status;
    private Integer total;
    private Integer success;
    private Integer failed;
    private Long operatorId;
    private LocalDateTime finishedAt;
}
