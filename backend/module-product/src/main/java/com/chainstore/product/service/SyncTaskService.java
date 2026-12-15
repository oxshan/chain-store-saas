package com.chainstore.product.service;

import com.chainstore.common.web.PageResult;
import com.chainstore.product.dto.SyncTaskDetailRspDTO;
import com.chainstore.product.dto.SyncTaskPageReqDTO;
import com.chainstore.product.dto.SyncTaskRspDTO;

/** 同步任务查询。 */
public interface SyncTaskService {

    PageResult<SyncTaskRspDTO> page(SyncTaskPageReqDTO req);

    /** 含每店结果。 */
    SyncTaskDetailRspDTO get(long id);
}
