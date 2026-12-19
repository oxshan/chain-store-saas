package com.chainstore.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.platform.enums.EnableStatus;
import com.chainstore.platform.model.Plan;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 套餐 Mapper（{@code plat_plan} 为平台级表）。 */
@Mapper
public interface PlanMapper extends BaseMapper<Plan> {

    IPage<Plan> selectPlanPage(Page<Plan> page, @Param("status") EnableStatus status);
}
