package com.chainstore.product.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 同步任务详情，含每店结果。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class SyncTaskDetailRspDTO extends SyncTaskRspDTO {

    private List<SyncTaskResultRspDTO> results = new ArrayList<>();
}
