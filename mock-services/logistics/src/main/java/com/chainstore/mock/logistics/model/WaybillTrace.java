package com.chainstore.mock.logistics.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.mock.logistics.enums.TrackState;
import java.time.LocalDateTime;
import lombok.Data;

/** 模拟轨迹（{@code waybill_trace}）。 */
@Data
@TableName("waybill_trace")
public class WaybillTrace {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long waybillId;
    private LocalDateTime traceTime;
    private String stateCode;
    private String context;
    private LocalDateTime createdAt;

    public TrackState resolveState() {
        return TrackState.ofCode(stateCode).orElseThrow(() -> new IllegalStateException("未知状态 " + stateCode));
    }
}
