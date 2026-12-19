package com.chainstore.mock.logistics.bo;

import com.chainstore.mock.logistics.enums.TrackState;
import java.time.LocalDateTime;
import lombok.Data;

/** 页面展示用的轨迹条目。 */
@Data
public class WaybillTracePageBO {

    private LocalDateTime traceTime;
    private TrackState state;
    private String context;
}
