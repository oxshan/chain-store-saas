package com.chainstore.store.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.store.model.Location;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface LocationMapper extends BaseMapper<Location> {

    List<Location> selectAllOrderByCode();

    List<Location> selectByIdsOrderByCode(@Param("ids") Collection<Long> ids);

    List<Location> selectActiveOrderByCode(@Param("type") String type);

    List<Location> selectActivePickupStores(@Param("keyword") String keyword);

    List<Location> selectFiltered(
            @Param("type") String type,
            @Param("status") String status,
            @Param("keyword") String keyword,
            @Param("scopeIds") Collection<Long> scopeIds);

    Location selectHqWarehouse();

    Location selectByCode(@Param("code") String code);

    long countActiveAndDisabled();
}
