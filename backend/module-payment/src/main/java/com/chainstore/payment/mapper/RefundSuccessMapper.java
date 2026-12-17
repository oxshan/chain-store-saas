package com.chainstore.payment.mapper;

import com.chainstore.payment.model.PayRefund;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RefundSuccessMapper {

    List<PayRefund> lockSuccessfulRefunds(@Param("paymentId") Long paymentId);
}
