package com.chainstore.order.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import tools.jackson.databind.json.JsonMapper;

class ItemSnapshotStoreTest {

    private final ItemSnapshotMapper snapshots = mock(ItemSnapshotMapper.class);
    private final ItemSnapshotStore store = new ItemSnapshotStore(snapshots);
    private final ItemSnapshot item = ItemSnapshot.builder()
            .title("蛋糕").imageKey("").specText("").spec(Map.of()).options(List.of())
            .originalPrice(0L).price(100L).sevenDayReturn(false).presaleLeadMinutes(0)
            .detail(JsonMapper.builder().build().createObjectNode()).build();

    @Test
    void existingDigestNeedsOnlyOneRead() {
        var existing = new com.chainstore.order.model.ItemSnapshot();
        existing.setId(123L);
        when(snapshots.selectByMd5(item.getMd5())).thenReturn(existing);

        assertThat(MerchantContext.callAs(11001L, () -> store.getOrCreate(item))).isEqualTo(123L);
        verify(snapshots).selectByMd5(item.getMd5());
        verifyNoMoreInteractions(snapshots);
    }

    @Test
    void propagatesOriginalDuplicateWhenThereIsNoMatchingDigest() {
        var conflict = new DuplicateKeyException("PRIMARY");
        when(snapshots.insert(any(com.chainstore.order.model.ItemSnapshot.class))).thenThrow(conflict);

        assertThatThrownBy(() -> MerchantContext.runAs(11002L, () -> store.getOrCreate(item))).isSameAs(conflict);
        verify(snapshots).selectByMd5ForShare(item.getMd5());
    }

    @Test
    void otherWriteFailuresAreNotRetried() {
        var failure = new DataIntegrityViolationException("数据过长");
        when(snapshots.insert(any(com.chainstore.order.model.ItemSnapshot.class))).thenThrow(failure);

        assertThatThrownBy(() -> MerchantContext.runAs(11003L, () -> store.getOrCreate(item))).isSameAs(failure);
        verify(snapshots).selectByMd5(item.getMd5());
        verify(snapshots).insert(any(com.chainstore.order.model.ItemSnapshot.class));
        verifyNoMoreInteractions(snapshots);
    }
}
