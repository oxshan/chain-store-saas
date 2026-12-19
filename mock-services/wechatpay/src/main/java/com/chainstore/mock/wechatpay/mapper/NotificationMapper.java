package com.chainstore.mock.wechatpay.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.mock.wechatpay.model.Notification;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface NotificationMapper extends BaseMapper<Notification> {

    List<Notification> selectDue(@Param("now") LocalDateTime now, @Param("limit") int limit);

    int claimDue(@Param("id") long id, @Param("leaseUntil") LocalDateTime leaseUntil, @Param("now") LocalDateTime now);

    int finishPending(@Param("id") long id, @Param("status") String status, @Param("nextAttemptAt") LocalDateTime nextAttemptAt,
            @Param("now") LocalDateTime now);

    int markSucceededIfNotSuccess(@Param("id") long id, @Param("now") LocalDateTime now);

    Notification selectByNotifyId(@Param("notifyId") String notifyId);

    List<Notification> selectRecent(@Param("limit") int limit);
}
