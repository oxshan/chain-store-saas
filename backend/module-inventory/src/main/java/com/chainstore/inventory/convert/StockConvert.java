package com.chainstore.inventory.convert;

import com.chainstore.inventory.dto.StockRspDTO;
import com.chainstore.inventory.model.SkuStock;
import java.util.Map;

/** {@link SkuStock} 与 {@link StockRspDTO} 转换。 */
public final class StockConvert {

    private StockConvert() {
    }

    public static boolean isLowStock(int available, int warnThreshold) {
        return warnThreshold > 0 && available <= warnThreshold;
    }

    public static StockRspDTO toRsp(SkuStock stock, Map<Long, String> locationNames) {
        int available = stock.getAvailable() == null ? 0 : stock.getAvailable();
        int warnThreshold = stock.getWarnThreshold() == null ? 0 : stock.getWarnThreshold();
        return StockRspDTO.builder()
                .id(stock.getId())
                .locationId(stock.getLocationId())
                .locationName(locationNames.get(stock.getLocationId()))
                .skuId(stock.getSkuId())
                .available(available)
                .warnThreshold(warnThreshold)
                .lowStock(isLowStock(available, warnThreshold))
                .updatedAt(stock.getUpdatedAt())
                .build();
    }
}
