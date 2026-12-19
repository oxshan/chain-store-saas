package com.chainstore.mock.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.mock.logistics.model.WaybillTrace;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface WaybillTraceMapper extends BaseMapper<WaybillTrace> {

    /** 全量轨迹，最新的在最前。 */
    List<WaybillTrace> selectByWaybillIdDesc(@Param("waybillId") long waybillId);
}
