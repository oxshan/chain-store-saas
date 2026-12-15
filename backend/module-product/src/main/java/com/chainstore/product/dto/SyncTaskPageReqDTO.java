package com.chainstore.product.dto;

import com.chainstore.common.web.PageQuery;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 同步任务分页查询（最新的在前）。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class SyncTaskPageReqDTO extends PageQuery {
}
