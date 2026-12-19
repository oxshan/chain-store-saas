package com.chainstore.mock.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.mock.logistics.model.PushTask;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface PushTaskMapper extends BaseMapper<PushTask> {

    int supersedePending(@Param("waybillId") long waybillId, @Param("supersededStatus") String supersededStatus,
            @Param("pendingStatus") String pendingStatus, @Param("now") LocalDateTime now);

    List<Long> selectDueTaskIds(@Param("pendingStatus") String pendingStatus, @Param("now") LocalDateTime now,
            @Param("limit") int limit);

    int claimTask(@Param("id") long id, @Param("sendingStatus") String sendingStatus,
            @Param("pendingStatus") String pendingStatus, @Param("now") LocalDateTime now);

    List<PushTask> selectByWaybillIdDesc(@Param("waybillId") long waybillId, @Param("limit") int limit);

    int finishAttempt(@Param("id") long id, @Param("status") String status, @Param("attempts") int attempts,
            @Param("nextAttemptAt") LocalDateTime nextAttemptAt, @Param("now") LocalDateTime now,
            @Param("sendingStatus") String sendingStatus);

    int releaseSending(@Param("pendingStatus") String pendingStatus, @Param("sendingStatus") String sendingStatus,
            @Param("now") LocalDateTime now);
}
