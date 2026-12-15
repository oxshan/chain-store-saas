package com.chainstore.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.auth.model.StaffAccount;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface StaffAccountMapper extends BaseMapper<StaffAccount> {

    /** 按手机号查账号（未删除）；没有返回 null。 */
    StaffAccount selectByPhone(@Param("phone") String phone);
}
