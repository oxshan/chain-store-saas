package com.chainstore.mock.wechatpay.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.mock.wechatpay.model.NotifyAttempt;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface NotifyAttemptMapper extends BaseMapper<NotifyAttempt> {

    List<NotifyAttempt> selectByNotificationId(@Param("notificationId") long notificationId);
}
