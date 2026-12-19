package com.chainstore.app.demo.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.app.demo.enums.DemoNoteStatus;
import com.chainstore.app.demo.model.DemoNote;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface DemoNoteMapper extends BaseMapper<DemoNote> {

    IPage<DemoNote> selectNotePage(Page<DemoNote> page, @Param("status") DemoNoteStatus status);

    List<DemoNote> selectFeedAfterId(@Param("cursorId") Long cursorId, @Param("limit") int limit);

    /** 手写 SQL 同样会被多租户插件加上 merchant_id 条件，不需要也不应该自己写。 */
    long countAll();

    List<Long> idsWithAlwaysTrueOr(@Param("title") String title);

    /** 反例，仅供隔离测试使用：自己写 merchant_id 会被多租户插件拒绝。 */
    int moveToMerchant(@Param("id") long id, @Param("merchantId") long merchantId);

    int renameById(@Param("id") long id, @Param("title") String title);
}
