package com.chainstore.member.api.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 积分抵扣试算结果（{@link com.chainstore.member.api.PointsApi#quoteDeduction}）。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PointsQuoteDTO {

    /** 实际会用掉的积分 */
    private int usablePoints;

    /** 抵扣金额（分） */
    private long deductAmount;
}
