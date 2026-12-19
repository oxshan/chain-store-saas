package com.chainstore.mock.sms.service;

import com.chainstore.mock.sms.dto.SmsMessageRspDTO;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 收到的短信：按模板渲染内容后存库，按时间倒序查询。 */
public interface SmsMessageService {

    int MAX_LIST_SIZE = 200;

    SmsMessageRspDTO save(String phone, String templateCode, Map<String, String> params);

    /** 最近的短信，时间倒序，最多 {@link #MAX_LIST_SIZE} 条；phone 不为空时只看这个手机号。 */
    List<SmsMessageRspDTO> recent(String phone, int limit);

    Optional<SmsMessageRspDTO> latest(String phone);
}
