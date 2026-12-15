package com.chainstore.mock.map.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.mock.map.model.TestPoi;
import java.util.List;

public interface TestPoiMapper extends BaseMapper<TestPoi> {

    /** 全部测试 POI，按 ID 升序。 */
    List<TestPoi> selectAllOrdered();
}
