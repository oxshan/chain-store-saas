package com.chainstore.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.order.model.ItemSnapshot;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ItemSnapshotMapper extends BaseMapper<ItemSnapshot> {

    ItemSnapshot selectByMd5(@Param("md5") String md5);

    ItemSnapshot selectByMd5ForShare(@Param("md5") String md5);

    List<ItemSnapshot> selectSnapshotsByIds(@Param("ids") Collection<Long> ids);
}
