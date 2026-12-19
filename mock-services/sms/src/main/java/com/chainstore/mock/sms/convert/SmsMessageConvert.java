package com.chainstore.mock.sms.convert;

import com.chainstore.mock.sms.dto.SmsMessageRspDTO;
import com.chainstore.mock.sms.model.SmsMessage;

public final class SmsMessageConvert {

    private SmsMessageConvert() {
    }

    public static SmsMessageRspDTO toRsp(SmsMessage message) {
        SmsMessageRspDTO dto = new SmsMessageRspDTO();
        dto.setMessageId(message.getMessageId());
        dto.setPhone(message.getPhone());
        dto.setTemplateCode(message.getTemplateCode());
        dto.setContent(message.getContent());
        dto.setCreatedAt(message.getCreatedAt());
        return dto;
    }
}
