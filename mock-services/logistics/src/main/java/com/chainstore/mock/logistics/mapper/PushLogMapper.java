package com.chainstore.mock.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.mock.logistics.bo.PushLogDetailBO;
import com.chainstore.mock.logistics.model.PushLog;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface PushLogMapper extends BaseMapper<PushLog> {

    /** 推送记录（附带任务触发类型与任务状态），最新的在最前。 */
    List<PushLogDetailBO> selectDetailsByWaybillId(@Param("waybillId") long waybillId, @Param("limit") int limit);
}
