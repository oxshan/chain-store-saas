package com.chainstore.mock.logistics.bo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 运单推进结果；运单未订阅时 {@code pushTaskId} 为 null。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AdvanceResultBO {

    private Long waybillId;
    private Long pushTaskId;
}
