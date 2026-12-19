package com.chainstore.app.demo.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.app.demo.convert.DemoNoteConvert;
import com.chainstore.app.demo.dto.DemoNoteCreateReqDTO;
import com.chainstore.app.demo.dto.DemoNotePageReqDTO;
import com.chainstore.app.demo.dto.DemoNoteRspDTO;
import com.chainstore.app.demo.enums.DemoErrorCode;
import com.chainstore.app.demo.enums.DemoNoteStatus;
import com.chainstore.app.demo.mapper.DemoNoteMapper;
import com.chainstore.app.demo.model.DemoNote;
import com.chainstore.app.demo.service.DemoNoteService;
import com.chainstore.common.error.BizException;
import com.chainstore.common.web.CursorCodec;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.common.web.CursorQuery;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DemoNoteServiceImpl implements DemoNoteService {

    /** 排序白名单：接口字段名 → 数据库列名。 */
    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "createdAt", "created_at", "priceAmount", "price_amount", "id", "id");

    private final DemoNoteMapper mapper;

    public DemoNoteServiceImpl(DemoNoteMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    @Transactional
    public DemoNoteRspDTO create(DemoNoteCreateReqDTO request) {
        DemoNote note = new DemoNote();
        note.setTitle(request.title().trim());
        note.setPriceAmount(request.priceAmount());
        note.setStatus(request.status() == null ? DemoNoteStatus.DRAFT : request.status());
        try {
            mapper.insert(note);
        } catch (DuplicateKeyException e) {
            // 唯一索引 (merchant_id, title) 是最终保障，不用"先查再插"
            throw BizException.withCause(DemoErrorCode.NOTE_TITLE_DUPLICATED, e, note.getTitle());
        }
        return DemoNoteConvert.toRsp(mapper.selectById(note.getId()));
    }

    @Override
    public DemoNoteRspDTO get(long id) {
        DemoNote note = mapper.selectById(id);
        if (note == null) {
            // 其他商户的记录在这里同样是"不存在"，不泄露它是否存在
            throw new BizException(DemoErrorCode.NOTE_NOT_FOUND);
        }
        return DemoNoteConvert.toRsp(note);
    }

    @Override
    public PageResult<DemoNoteRspDTO> page(DemoNotePageReqDTO query) {
        Page<DemoNote> page = query.toPage(SORT_COLUMNS, SortOrder.desc("id"));
        IPage<DemoNote> result = mapper.selectNotePage(page, query.getStatus());
        return PageResult.of(result, DemoNoteConvert::toRsp);
    }

    /** 游标分页：按 id 倒序，多查一条判断是否还有下一页。 */
    @Override
    public CursorPageResult<DemoNoteRspDTO> feed(CursorQuery query) {
        IdCursor cursor = CursorCodec.decode(query.getCursor(), IdCursor.class);
        List<DemoNote> rows = mapper.selectFeedAfterId(cursor == null ? null : cursor.id(), query.getPageSize() + 1);
        return CursorPageResult.of(rows, query.getPageSize(),
                last -> CursorCodec.encode(new IdCursor(last.getId())), DemoNoteConvert::toRsp);
    }

    @Override
    @Transactional
    public void delete(long id) {
        if (mapper.deleteById(id) == 0) {
            throw new BizException(DemoErrorCode.NOTE_NOT_FOUND);
        }
    }

    record IdCursor(Long id) {
    }
}
