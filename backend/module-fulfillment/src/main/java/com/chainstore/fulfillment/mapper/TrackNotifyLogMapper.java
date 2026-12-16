package com.chainstore.fulfillment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.fulfillment.model.TrackNotifyLog;
import org.apache.ibatis.annotations.Mapper;

/** 物流推送日志 Mapper（平台级表，无 merchant_id）。 */
@Mapper
public interface TrackNotifyLogMapper extends BaseMapper<TrackNotifyLog> {
}
