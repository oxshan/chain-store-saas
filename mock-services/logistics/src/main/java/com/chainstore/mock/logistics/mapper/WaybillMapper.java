package com.chainstore.mock.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.mock.logistics.model.Waybill;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface WaybillMapper extends BaseMapper<Waybill> {

    Waybill selectByComAndNum(@Param("com") String com, @Param("num") String num);

    /** 加行锁读取，必须在事务里调用。 */
    Waybill selectByIdForUpdate(@Param("id") long id);

    /** 最近更新的运单在前；keywordPattern 为空表示不筛选。 */
    List<Waybill> selectRecent(@Param("keywordPattern") String keywordPattern, @Param("limit") int limit);

    List<Long> selectDueForAdvance(@Param("monitorStatus") String monitorStatus, @Param("now") LocalDateTime now,
            @Param("limit") int limit);

    int updateState(@Param("id") long id, @Param("stateCode") String stateCode, @Param("monitorStatus") String monitorStatus,
            @Param("autoAdvance") boolean autoAdvance, @Param("nextAdvanceAt") LocalDateTime nextAdvanceAt,
            @Param("now") LocalDateTime now);

    int updateAutoAdvance(@Param("id") long id, @Param("autoAdvance") boolean autoAdvance,
            @Param("nextAdvanceAt") LocalDateTime nextAdvanceAt, @Param("now") LocalDateTime now);

    int updateSubscription(@Param("id") long id, @Param("callbackUrl") String callbackUrl, @Param("salt") String salt,
            @Param("resultv2") String resultv2, @Param("phone") String phone, @Param("now") LocalDateTime now);
}
