package com.chainstore.mock.logistics.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.mock.logistics.enums.TrackState;
import java.time.LocalDateTime;
import lombok.Data;

/** 模拟运单（{@code waybill}）。 */
@Data
@TableName("waybill")
public class Waybill {

    public static final String MONITOR_POLLING = "polling";
    public static final String MONITOR_SHUTDOWN = "shutdown";

    @TableId(type = IdType.AUTO)
    private Long id;
    private String com;
    private String num;
    private String stateCode;
    private String monitorStatus;
    private Boolean autoAdvance;
    private LocalDateTime nextAdvanceAt;
    private Boolean subscribed;
    private String callbackUrl;
    private String salt;
    private String resultv2;
    private String phone;
    private LocalDateTime subscribedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public TrackState resolveState() {
        return TrackState.ofCode(stateCode).orElseThrow(() -> new IllegalStateException("未知状态 " + stateCode));
    }

    public boolean finished() {
        return MONITOR_SHUTDOWN.equals(monitorStatus);
    }
}
