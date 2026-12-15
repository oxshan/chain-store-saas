package com.chainstore.marketing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.marketing.model.FullReduction;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface FullReductionMapper extends BaseMapper<FullReduction> {

    IPage<FullReduction> selectActivityPage(
            IPage<FullReduction> page,
            @Param("status") String status,
            @Param("keyword") String keyword);

    List<FullReduction> selectActiveOverlappingForUpdate(
            @Param("startAt") LocalDateTime startAt,
            @Param("endAt") LocalDateTime endAt,
            @Param("excludeId") Long excludeId);

    List<FullReduction> selectActiveAt(@Param("now") LocalDateTime now);

    int updateStatusToStopped(@Param("id") long id, @Param("now") LocalDateTime now);
}
