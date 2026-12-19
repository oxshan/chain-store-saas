package com.chainstore.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.platform.model.PlatAdmin;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 平台管理员 Mapper（{@code plat_admin} 为平台级表）。 */
@Mapper
public interface PlatAdminMapper extends BaseMapper<PlatAdmin> {

    PlatAdmin selectByUsername(@Param("username") String username);
}
