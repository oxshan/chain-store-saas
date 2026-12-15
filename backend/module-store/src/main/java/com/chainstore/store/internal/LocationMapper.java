package com.chainstore.store.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 条件查询见 resources/mapper/store/LocationMapper.xml。 */
@Mapper
public interface LocationMapper extends BaseMapper<Location> {

    /** 当前商户的全部库存点（含已停用，不含已删除），按编码、ID 升序。 */
    List<Location> selectAllOrderByCode();

    /** 按 ID 查当前商户的库存点（含已停用，不含已删除），按编码、ID 升序。ids 非空。 */
    List<Location> selectByIdsOrderByCode(@Param("ids") Collection<Long> ids);
}
