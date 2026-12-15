package com.chainstore.product.dto;

import com.chainstore.product.enums.SyncTaskStatus;
import com.chainstore.product.enums.SyncTaskType;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 同步任务。 */
@Data
public class SyncTaskRspDTO {

    private Long id;
    private SyncTaskType taskType;
    private SyncTaskStatus status;
    /** 总部商品 × 门店 的组合数 */
    private Integer total;
    private Integer success;
    private Integer failed;
    /** 涉及的商品标题（最多 3 个） */
    private List<String> productTitles = new ArrayList<>();
    private Integer productCount;
    private Integer locationCount;
    /** 操作人；自动触发为 null */
    private Long operatorId;
    private LocalDateTime createdAt;
    private LocalDateTime finishedAt;
}
