package com.chainstore.mock.map.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.mock.map.model.CallLog;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface CallLogMapper extends BaseMapper<CallLog> {

    /** 最近的调用记录，最新的在前；api 为空表示不限接口。 */
    List<CallLog> selectRecent(@Param("api") String api, @Param("limit") int limit);

    /** 删除 ID 小于 minId 的记录。 */
    int deleteBelowId(@Param("minId") long minId);
}
