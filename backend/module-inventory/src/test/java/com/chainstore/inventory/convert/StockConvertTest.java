package com.chainstore.inventory.convert;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.inventory.dto.StockRspDTO;
import com.chainstore.inventory.model.SkuStock;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StockConvertTest {

    @Test
    void lowStockIsFalseWhenThresholdIsZero() {
        assertThat(StockConvert.isLowStock(0, 0)).isFalse();
        assertThat(StockConvert.isLowStock(5, 0)).isFalse();
    }

    @Test
    void lowStockIsTrueWhenAvailableAtOrBelowPositiveThreshold() {
        assertThat(StockConvert.isLowStock(0, 5)).isTrue();
        assertThat(StockConvert.isLowStock(5, 5)).isTrue();
        assertThat(StockConvert.isLowStock(6, 5)).isFalse();
    }

    @Test
    void toRspMapsFieldsAndLocationName() {
        SkuStock stock = new SkuStock();
        stock.setId(101L);
        stock.setLocationId(201L);
        stock.setSkuId(301L);
        stock.setAvailable(3);
        stock.setWarnThreshold(5);
        LocalDateTime updatedAt = LocalDateTime.of(2026, 12, 15, 16, 30, 0);
        stock.setUpdatedAt(updatedAt);

        StockRspDTO rsp = StockConvert.toRsp(stock, Map.of(201L, "静安寺烘焙坊"));

        assertThat(rsp.getId()).isEqualTo(101L);
        assertThat(rsp.getLocationId()).isEqualTo(201L);
        assertThat(rsp.getLocationName()).isEqualTo("静安寺烘焙坊");
        assertThat(rsp.getSkuId()).isEqualTo(301L);
        assertThat(rsp.getAvailable()).isEqualTo(3);
        assertThat(rsp.getWarnThreshold()).isEqualTo(5);
        assertThat(rsp.getLowStock()).isTrue();
        assertThat(rsp.getUpdatedAt()).isEqualTo(updatedAt);
    }
}
