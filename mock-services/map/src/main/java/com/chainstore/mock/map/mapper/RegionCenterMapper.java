package com.chainstore.mock.map.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.mock.map.model.RegionCenter;
import java.util.List;

public interface RegionCenterMapper extends BaseMapper<RegionCenter> {

    /** 全部区划，按编码升序。 */
    List<RegionCenter> selectAllOrdered();
}
