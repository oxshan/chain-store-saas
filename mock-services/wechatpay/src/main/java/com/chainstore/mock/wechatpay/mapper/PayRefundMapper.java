package com.chainstore.mock.wechatpay.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.mock.wechatpay.model.PayRefund;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface PayRefundMapper extends BaseMapper<PayRefund> {

    PayRefund selectBySpMchidAndOutRefundNo(@Param("spMchid") String spMchid, @Param("outRefundNo") String outRefundNo);

    List<PayRefund> selectRecent(@Param("limit") int limit);

    /** 处理中、且申请时间不晚于 before 的退款。 */
    List<PayRefund> selectProcessingBefore(@Param("before") LocalDateTime before, @Param("limit") int limit);

    /** 处理中 → 退款成功。 */
    int markRefundSucceeded(@Param("id") long id, @Param("now") LocalDateTime now);
}
