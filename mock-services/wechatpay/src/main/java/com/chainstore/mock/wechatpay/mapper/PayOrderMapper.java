package com.chainstore.mock.wechatpay.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.mock.wechatpay.model.PayOrder;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface PayOrderMapper extends BaseMapper<PayOrder> {

    PayOrder selectBySpMchidAndOutTradeNo(@Param("spMchid") String spMchid, @Param("outTradeNo") String outTradeNo);

    PayOrder selectBySpMchidAndTransactionId(@Param("spMchid") String spMchid, @Param("transactionId") String transactionId);

    PayOrder selectByPrepayId(@Param("prepayId") String prepayId);

    List<PayOrder> selectRecent(@Param("limit") int limit);

    /** 未支付 → 支付成功。 */
    int markPaid(@Param("id") long id, @Param("transactionId") String transactionId, @Param("payerOpenid") String payerOpenid,
            @Param("now") LocalDateTime now);

    /** 未支付 → 已关闭。 */
    int markClosed(@Param("id") long id, @Param("now") LocalDateTime now);

    /** 占用可退金额：已支付且累计退款不超过订单金额时才成功，同时把订单置为"转入退款"。 */
    int reserveRefund(@Param("id") long id, @Param("amount") long amount, @Param("now") LocalDateTime now);
}
