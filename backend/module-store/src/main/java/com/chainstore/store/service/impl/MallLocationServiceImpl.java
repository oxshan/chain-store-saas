package com.chainstore.store.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.region.RegionService;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.store.api.PickupSlotApi;
import com.chainstore.store.convert.LocationConvert;
import com.chainstore.store.convert.PickupSlotConvert;
import com.chainstore.store.dto.MallLocationRspDTO;
import com.chainstore.store.dto.PickupSlotRspDTO;
import com.chainstore.store.mapper.LocationMapper;
import com.chainstore.store.model.Location;
import com.chainstore.store.service.MallLocationService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** C 端商城门店列表与自提时段查询实现。 */
@Service
public class MallLocationServiceImpl implements MallLocationService {

    private static final int DEFAULT_DAYS_WITHOUT_DATE = 7;

    private final MerchantApi merchantApi;
    private final LocationMapper locations;
    private final PickupSlotApi pickupSlotApi;
    private final RegionService regionService;
    private final JsonMapper json;
    private final Clock clock;

    public MallLocationServiceImpl(
            MerchantApi merchantApi,
            LocationMapper locations,
            PickupSlotApi pickupSlotApi,
            RegionService regionService,
            JsonMapper json,
            Clock clock) {
        this.merchantApi = merchantApi;
        this.locations = locations;
        this.pickupSlotApi = pickupSlotApi;
        this.regionService = regionService;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public List<MallLocationRspDTO> listPickupStores(String shopCode, BigDecimal lat, BigDecimal lng, String keyword) {
        MerchantInfo shop = merchantApi.requireOpenShop(shopCode);
        String trimmedKeyword = keyword != null && !keyword.isBlank() ? keyword.trim() : null;
        return MerchantContext.callAs(shop.id(), () -> {
            List<Location> stores = locations.selectActivePickupStores(trimmedKeyword);
            List<MallLocationRspDTO> list = stores.stream()
                    .map(loc -> {
                        Integer dist = GeoDistanceCalculator.distanceMeters(lat, lng, loc.getLat(), loc.getLng());
                        return LocationConvert.toMallRsp(loc, dist, regionService, json);
                    })
                    .toList();
            if (lat != null && lng != null) {
                return list.stream()
                        .sorted(Comparator
                                .comparing(MallLocationRspDTO::getDistanceMeters, Comparator.nullsLast(Comparator.naturalOrder()))
                                .thenComparing(MallLocationRspDTO::getCode, Comparator.nullsLast(Comparator.naturalOrder()))
                                .thenComparing(MallLocationRspDTO::getId))
                        .toList();
            }
            return list;
        });
    }

    @Override
    public List<PickupSlotRspDTO> listPickupSlots(
            String shopCode, long locationId, LocalDate date, Integer days, Integer leadMinutes) {
        if (leadMinutes != null && leadMinutes < 0) {
            throw new BizException(CommonErrorCode.PARAM_INVALID);
        }
        int effectiveDays = days != null ? days : (date != null ? 1 : DEFAULT_DAYS_WITHOUT_DATE);
        if (effectiveDays < 1 || effectiveDays > 30) {
            throw new BizException(CommonErrorCode.PARAM_INVALID);
        }
        MerchantInfo shop = merchantApi.requireOpenShop(shopCode);
        return MerchantContext.callAs(shop.id(), () -> {
            LocalDateTime now = LocalDateTime.now(clock).plusMinutes(leadMinutes == null ? 0 : leadMinutes);
            LocalDateTime earliest;
            if (date != null) {
                LocalDate lastDate = date.plusDays(effectiveDays - 1L);
                if (lastDate.isBefore(now.toLocalDate())) {
                    return List.of();
                }
                LocalDateTime dateStart = date.atStartOfDay();
                earliest = dateStart.isAfter(now) ? dateStart : now;
            } else {
                earliest = now;
            }
            return pickupSlotApi.listAvailable(locationId, earliest, effectiveDays).stream()
                    .map(PickupSlotConvert::toSlotRsp)
                    .toList();
        });
    }
}
