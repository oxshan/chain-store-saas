package com.chainstore.fulfillment.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 物流推送日志实体（{@code ful_track_notify_log}），平台级表，无 merchant_id、无逻辑删除。 */
@Data
@TableName("ful_track_notify_log")
public class TrackNotifyLog {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private String provider;
    private String companyCode;
    private String waybillNo;
    private String rawBody;
    private Boolean signatureValid;
    private String processResult;
    private LocalDateTime createdAt;
}
