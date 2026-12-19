package com.chainstore.app.demo.service;

import com.chainstore.app.demo.dto.DemoNoteCreateReqDTO;
import com.chainstore.app.demo.dto.DemoNotePageReqDTO;
import com.chainstore.app.demo.dto.DemoNoteRspDTO;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.common.web.CursorQuery;
import com.chainstore.common.web.PageResult;

/** 示例业务接口。 */
public interface DemoNoteService {

    DemoNoteRspDTO create(DemoNoteCreateReqDTO request);

    DemoNoteRspDTO get(long id);

    PageResult<DemoNoteRspDTO> page(DemoNotePageReqDTO query);

    CursorPageResult<DemoNoteRspDTO> feed(CursorQuery query);

    void delete(long id);
}
