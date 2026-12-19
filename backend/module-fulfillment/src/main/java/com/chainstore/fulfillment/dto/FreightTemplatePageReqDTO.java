package com.chainstore.fulfillment.dto;

import com.chainstore.common.web.PageQuery;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 运费模板列表查询：sort 白名单 updatedAt、id，默认按更新时间倒序。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class FreightTemplatePageReqDTO extends PageQuery {
}
