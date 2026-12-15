package com.chainstore.store.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.store.api.StoreErrorCode;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import com.chainstore.store.api.dto.LocationType;
import com.chainstore.store.convert.PickupSlotConvert;
import com.chainstore.store.dto.PickupBlackoutCreateReqDTO;
import com.chainstore.store.dto.PickupBlackoutRspDTO;
import com.chainstore.store.dto.PickupSlotRuleItemReqDTO;
import com.chainstore.store.dto.PickupSlotRuleRspDTO;
import com.chainstore.store.dto.PickupSlotRulesSaveReqDTO;
import com.chainstore.store.mapper.PickupBlackoutMapper;
import com.chainstore.store.mapper.PickupSlotRuleMapper;
import com.chainstore.store.model.PickupBlackout;
import com.chainstore.store.model.PickupSlotRule;
import com.chainstore.store.service.PickupSlotConfigService;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 商户后台自提时段规则与不可预约日期配置实现。 */
@Service
public class PickupSlotConfigServiceImpl implements PickupSlotConfigService {

    private final StoreLocationApi storeLocationApi;
    private final PickupSlotRuleMapper rules;
    private final PickupBlackoutMapper blackouts;

    public PickupSlotConfigServiceImpl(
            StoreLocationApi storeLocationApi,
            PickupSlotRuleMapper rules,
            PickupBlackoutMapper blackouts) {
        this.storeLocationApi = storeLocationApi;
        this.rules = rules;
        this.blackouts = blackouts;
    }

    @Override
    public List<PickupSlotRuleRspDTO> listRules(long locationId) {
        storeLocationApi.requireAccessible(locationId);
        return rules.selectByLocationId(locationId).stream()
                .map(PickupSlotConvert::toRuleRsp)
                .toList();
    }

    @Override
    @Transactional
    public List<PickupSlotRuleRspDTO> saveRules(long locationId, PickupSlotRulesSaveReqDTO request) {
        LocationInfo location = storeLocationApi.requireAccessible(locationId);
        if (location.getType() != LocationType.STORE) {
            throw new BizException(StoreErrorCode.PICKUP_NOT_ENABLED);
        }
        validateRules(request.getRules());

        rules.deleteByLocationId(locationId);
        for (PickupSlotRuleItemReqDTO item : request.getRules()) {
            PickupSlotRule entity = new PickupSlotRule();
            entity.setLocationId(locationId);
            entity.setWeekdays(PickupSlotConvert.joinWeekdays(item.getWeekdays()));
            entity.setStartTime(item.getStartTime());
            entity.setEndTime(item.getEndTime());
            entity.setSlotMinutes(item.getSlotMinutes());
            entity.setCapacityPerSlot(item.getCapacityPerSlot());
            rules.insert(entity);
        }
        return rules.selectByLocationId(locationId).stream()
                .map(PickupSlotConvert::toRuleRsp)
                .toList();
    }

    @Override
    public List<PickupBlackoutRspDTO> listBlackouts(long locationId) {
        storeLocationApi.requireAccessible(locationId);
        return blackouts.selectByLocationId(locationId).stream()
                .map(PickupSlotConvert::toBlackoutRsp)
                .toList();
    }

    @Override
    @Transactional
    public PickupBlackoutRspDTO createBlackout(long locationId, PickupBlackoutCreateReqDTO request) {
        LocationInfo location = storeLocationApi.requireAccessible(locationId);
        if (location.getType() != LocationType.STORE) {
            throw new BizException(StoreErrorCode.PICKUP_NOT_ENABLED);
        }
        PickupBlackout entity = new PickupBlackout();
        entity.setLocationId(locationId);
        entity.setBlackoutDate(request.getBlackoutDate());
        entity.setReason(request.getReason() == null ? null : request.getReason().trim());
        try {
            blackouts.insert(entity);
        } catch (DuplicateKeyException e) {
            throw new BizException(StoreErrorCode.BLACKOUT_DATE_EXISTS);
        }
        return PickupSlotConvert.toBlackoutRsp(entity);
    }

    @Override
    @Transactional
    public void deleteBlackout(long locationId, long blackoutId) {
        storeLocationApi.requireAccessible(locationId);
        int deleted = blackouts.deleteByIdAndLocationId(blackoutId, locationId);
        if (deleted == 0) {
            throw new BizException(StoreErrorCode.BLACKOUT_NOT_FOUND);
        }
    }

    private void validateRules(List<PickupSlotRuleItemReqDTO> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        record Window(LocalTime start, LocalTime end) {
        }
        Map<Integer, List<Window>> windowsByWeekday = new HashMap<>();
        for (PickupSlotRuleItemReqDTO item : items) {
            if (!item.getEndTime().isAfter(item.getStartTime())) {
                throw new BizException(StoreErrorCode.PICKUP_RULE_INVALID);
            }
            LocalTime firstEnd = item.getStartTime().plusMinutes(item.getSlotMinutes());
            if (!firstEnd.isAfter(item.getStartTime()) || firstEnd.isAfter(item.getEndTime())) {
                throw new BizException(StoreErrorCode.PICKUP_RULE_INVALID);
            }
            List<Integer> uniqueWeekdays = item.getWeekdays().stream().distinct().toList();
            for (Integer day : uniqueWeekdays) {
                List<Window> list = windowsByWeekday.computeIfAbsent(day, k -> new ArrayList<>());
                for (Window existing : list) {
                    boolean overlaps = item.getStartTime().isBefore(existing.end()) && existing.start().isBefore(item.getEndTime());
                    if (overlaps) {
                        throw new BizException(StoreErrorCode.PICKUP_RULE_INVALID);
                    }
                }
                list.add(new Window(item.getStartTime(), item.getEndTime()));
            }
        }
    }
}
