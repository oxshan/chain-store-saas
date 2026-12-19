package com.chainstore.mock.logistics.bo;

import com.chainstore.mock.logistics.enums.TrackState;
import java.time.LocalDateTime;
import lombok.Data;

/** 页面展示用的运单摘要（包含页面表单所需的 ID、salt 等信息）。 */
@Data
public class WaybillPageBO {

    private Long id;
    private String com;
    private String num;
    private TrackState state;
    private String monitorStatus;
    private boolean finished;
    private boolean autoAdvance;
    private LocalDateTime nextAdvanceAt;
    private boolean subscribed;
    private String callbackUrl;
    private String salt;
    private String resultv2;
    private LocalDateTime subscribedAt;
}
