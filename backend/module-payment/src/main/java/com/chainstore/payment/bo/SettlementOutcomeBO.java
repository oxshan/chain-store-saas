package com.chainstore.payment.bo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 支付/退款入账结算结果。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SettlementOutcomeBO {

    private String processResult;

    private String errorMsg;

    public static SettlementOutcomeBO of(String processResult) {
        return new SettlementOutcomeBO(processResult, null);
    }

    public static SettlementOutcomeBO failed(String errorMsg) {
        return new SettlementOutcomeBO("FAILED", errorMsg);
    }
}
