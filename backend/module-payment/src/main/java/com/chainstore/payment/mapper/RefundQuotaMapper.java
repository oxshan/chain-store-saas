package com.chainstore.payment.mapper;

import com.chainstore.payment.bo.RefundQuotaBO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RefundQuotaMapper {

    RefundQuotaBO selectByPayOrderId(@Param("payOrderId") long payOrderId);
}
