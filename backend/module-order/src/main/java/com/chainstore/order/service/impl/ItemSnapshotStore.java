package com.chainstore.order.service.impl;

import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.order.mapper.ItemSnapshotMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
class ItemSnapshotStore {

    private final ItemSnapshotMapper snapshots;

    @Transactional(propagation = Propagation.MANDATORY)
    public long getOrCreate(ItemSnapshot snapshot) {
        MerchantContext.require();
        String md5 = snapshot.getMd5();
        var existing = snapshots.selectByMd5(md5);
        if (existing != null) {
            return existing.getId();
        }
        var row = com.chainstore.order.model.ItemSnapshot.builder()
                .md5(md5)
                .title(snapshot.getTitle())
                .imageKey(snapshot.getImageKey())
                .specText(snapshot.getSpecText())
                .specJson(snapshot.getSpecJson())
                .optionsJson(snapshot.getOptionsJson())
                .originalPrice(snapshot.getOriginalPrice())
                .price(snapshot.getPrice())
                .sevenDayReturn(snapshot.isSevenDayReturn())
                .presaleLeadMinutes(snapshot.getPresaleLeadMinutes())
                .detail(snapshot.getDetail())
                .build();
        try {
            snapshots.insert(row);
            return row.getId();
        } catch (DuplicateKeyException conflict) {
            var winner = snapshots.selectByMd5ForShare(md5);
            if (winner == null) {
                throw conflict;
            }
            return winner.getId();
        }
    }
}
