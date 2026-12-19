package com.chainstore.app.demo.convert;

import com.chainstore.app.demo.dto.DemoNoteRspDTO;
import com.chainstore.app.demo.model.DemoNote;

/** 示例实体与 DTO 转换。 */
public final class DemoNoteConvert {

    private DemoNoteConvert() {
    }

    public static DemoNoteRspDTO toRsp(DemoNote note) {
        return new DemoNoteRspDTO(note.getId(), note.getTitle(), note.getStatus(), note.getPriceAmount(), note.getCreatedAt());
    }
}
