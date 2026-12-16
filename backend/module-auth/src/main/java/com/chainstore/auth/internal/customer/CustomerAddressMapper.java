package com.chainstore.auth.internal.customer;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface CustomerAddressMapper extends BaseMapper<CustomerAddress> {

    CustomerAddress selectOwnedAddress(@Param("customerId") long customerId, @Param("addressId") long addressId);
}
