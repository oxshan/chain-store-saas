package com.chainstore.store.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.store.internal.Location;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 开店初始化引导专用的库存点查询与总部仓写入 Mapper（多租户插件自动注入 merchant_id）。 */
@Mapper
public interface ShopSetupLocationMapper extends BaseMapper<Location> {

    List<Location> selectActiveStoresOrderByCode();

    int countActiveHqWarehouses();

    int countByCode(@Param("code") String code);
}
