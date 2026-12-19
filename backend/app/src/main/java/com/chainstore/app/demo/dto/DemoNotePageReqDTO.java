package com.chainstore.app.demo.dto;

import com.chainstore.app.demo.enums.DemoNoteStatus;
import com.chainstore.common.web.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;

/** 示例列表筛选条件：继承 PageQuery 得到 pageNo / pageSize / sort。 */
public class DemoNotePageReqDTO extends PageQuery {

    @Schema(description = "按状态筛选")
    private DemoNoteStatus status;

    public DemoNoteStatus getStatus() {
        return status;
    }

    public void setStatus(DemoNoteStatus status) {
        this.status = status;
    }
}
