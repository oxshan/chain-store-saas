package com.chainstore.mock.sms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.mock.sms.model.SmsMessage;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface SmsMessageMapper extends BaseMapper<SmsMessage> {

    /** 最近的短信，按 ID 倒序；phone 为空表示不限手机号。 */
    List<SmsMessage> selectRecent(@Param("phone") String phone, @Param("limit") int limit);
}
