package com.chainstore.inventory.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.inventory.mapper.StockAlertSummaryMapper;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StockAlertSummaryApiImplTest {

    @Mock
    private StockAlertSummaryMapper stockAlertSummaryMapper;

    private StockAlertSummaryApiImpl api;

    @BeforeEach
    void setUp() {
        api = new StockAlertSummaryApiImpl(stockAlertSummaryMapper);
    }

    @Test
    void countWarningStocksRequiresMerchantContext() {
        assertThatThrownBy(() -> api.countWarningStocks(null))
                .isInstanceOf(MissingMerchantContextException.class);
        verifyNoInteractions(stockAlertSummaryMapper);
    }

    @Test
    void countWarningStocksPassesNullForAllLocations() {
        when(stockAlertSummaryMapper.countWarningStocks(null)).thenReturn(7L);

        long count = MerchantContext.callAs(1001L, () -> api.countWarningStocks(null));

        assertThat(count).isEqualTo(7L);
        verify(stockAlertSummaryMapper).countWarningStocks(null);
    }

    @Test
    void countWarningStocksReturnsZeroForEmptyOrAllNullCollectionWithoutQuery() {
        long emptyCount = MerchantContext.callAs(1001L, () -> api.countWarningStocks(List.of()));
        long allNullCount = MerchantContext.callAs(1001L, () -> api.countWarningStocks(Arrays.asList(null, null)));

        assertThat(emptyCount).isZero();
        assertThat(allNullCount).isZero();
        verifyNoInteractions(stockAlertSummaryMapper);
    }

    @Test
    void countWarningStocksDeduplicatesLocationIdsAndSkipsNulls() {
        Set<Long> expected = new LinkedHashSet<>(List.of(10L, 20L));
        when(stockAlertSummaryMapper.countWarningStocks(expected)).thenReturn(3L);

        long count = MerchantContext.callAs(1001L,
                () -> api.countWarningStocks(Arrays.asList(10L, null, 20L, 10L)));

        assertThat(count).isEqualTo(3L);
        verify(stockAlertSummaryMapper).countWarningStocks(expected);
    }
}
