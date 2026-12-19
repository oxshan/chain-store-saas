package com.chainstore.mock.wechatpay.service;

import com.chainstore.mock.wechatpay.dto.NotificationRspDTO;
import com.chainstore.mock.wechatpay.dto.NotifyAttemptRspDTO;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 回调通知：生成报文（resource 用 APIv3 密钥加密）、带平台签名推送、失败后按节奏重试、手动重发。
 */
public interface NotificationService {

    /**
     * 新建一条通知，等后台任务推送（在业务事务里调用，事务提交后才会被推送）。
     *
     * @param eventType    {@code TRANSACTION.SUCCESS} / {@code REFUND.SUCCESS}
     * @param originalType 加密前的对象类型：{@code transaction} / {@code refund}，同时用作 associated_data
     */
    void create(String eventType, String originalType, String summary, String bizNo, String subMchid, String notifyUrl,
            Map<String, Object> resource);

    /** 推送所有到时间的通知。返回推送了几条。 */
    int deliverDue();

    /**
     * 手动重发一次（不影响自动重试的节奏）。对方这次应答成功的话，还在等待重试的通知也标记为成功。
     *
     * @return 是否推送成功；通知不存在返回 empty
     */
    Optional<Boolean> resend(String notifyId);

    List<NotificationRspDTO> recent();

    List<NotifyAttemptRspDTO> attempts(long notificationId);
}
