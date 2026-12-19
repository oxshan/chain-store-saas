package com.chainstore.mock.logistics.bo;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 页面右侧选中运单的详情数据。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class WaybillPageDetailBO {

    private WaybillPageBO waybill;
    private List<WaybillTracePageBO> traces;
    private List<PushLogDetailBO> pushLogs;
}
