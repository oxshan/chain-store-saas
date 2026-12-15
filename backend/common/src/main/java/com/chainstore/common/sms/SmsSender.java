package com.chainstore.common.sms;

import java.util.Map;

/**
 * 短信通道抽象（PRD M7b）。第一期只有 {@link MockSmsSender}（对接 {@code mock-services/sms}），
 * 以后接真实通道时新增实现，用配置 {@code chainstore.sms.provider} 切换。
 *
 * <p>业务代码不要直接用它，请用 {@link SmsService}：它会同时写发送日志 {@code sys_sms_log}。
 */
public interface SmsSender {

    /** 通道标识，写入 {@code sys_sms_log.provider}，例如 {@code MOCK}。 */
    String provider();

    /**
     * 发送一条模板短信。
     *
     * @param phone        手机号
     * @param templateCode 通道侧登记的模板码
     * @param params       模板参数
     * @return 通道返回的消息 ID
     * @throws SmsSendException 通道拒绝或网络失败
     */
    String send(String phone, String templateCode, Map<String, String> params);
}
