package com.chainstore.common.notification.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.common.notification.enums.NotificationStatus;
import com.chainstore.common.notification.model.NotificationLog;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 短信通知记录 Mapper（SQL 写在 {@code mapper/common/NotificationLogMapper.xml}）。 */
@Mapper
public interface NotificationLogMapper extends BaseMapper<NotificationLog> {

    /** 幂等插入初始记录；同 event_id 已存在时忽略并返回 0。 */
    int insertIgnore(NotificationLog log);

    /** 按 event_id 查询记录。 */
    NotificationLog selectByEventId(@Param("eventId") String eventId);

    /** 按 event_id 加行锁查询（用于并发消费同事件时串行化幂等检查）。 */
    NotificationLog selectByEventIdForUpdate(@Param("eventId") String eventId);

    /** 更新发送结果（状态、重试次数、失败原因、更新时间）。 */
    int updateResult(
            @Param("id") Long id,
            @Param("status") NotificationStatus status,
            @Param("retryCount") int retryCount,
            @Param("failReason") String failReason,
            @Param("updatedAt") LocalDateTime updatedAt);
}
