package com.chainstore.mock.logistics.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 运单详情（轨迹、推送任务、推送记录都是最新的在最前）。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class WaybillDetailRspDTO {

    private WaybillRspDTO waybill;
    private List<WaybillTraceRspDTO> traces;
    private List<PushTaskRspDTO> pushes;
    private List<PushLogRspDTO> pushLogs;
}
