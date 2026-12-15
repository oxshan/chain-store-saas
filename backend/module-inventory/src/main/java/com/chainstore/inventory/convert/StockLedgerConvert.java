package com.chainstore.inventory.convert;

import com.chainstore.inventory.dto.StockLedgerRspDTO;
import com.chainstore.inventory.model.StockLedger;
import java.util.Map;

/** {@link StockLedger} 与 {@link StockLedgerRspDTO} 转换。 */
public final class StockLedgerConvert {

    private StockLedgerConvert() {
    }

    public static StockLedgerRspDTO toRsp(StockLedger ledger, Map<Long, String> locationNames) {
        return StockLedgerRspDTO.builder()
                .id(ledger.getId())
                .locationId(ledger.getLocationId())
                .locationName(locationNames.get(ledger.getLocationId()))
                .skuId(ledger.getSkuId())
                .changeQty(ledger.getChangeQty())
                .balanceAfter(ledger.getBalanceAfter())
                .bizType(ledger.getBizType())
                .bizNo(ledger.getBizNo())
                .reason(ledger.getReason())
                .operatorId(ledger.getOperatorId())
                .createdAt(ledger.getCreatedAt())
                .build();
    }
}
