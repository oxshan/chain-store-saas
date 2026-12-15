package com.chainstore.store.service;

import com.chainstore.store.dto.MallLocationRspDTO;
import com.chainstore.store.dto.PickupSlotRspDTO;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** C 端商城门店列表与自提时段查询服务。 */
public interface MallLocationService {

    List<MallLocationRspDTO> listPickupStores(String shopCode, BigDecimal lat, BigDecimal lng, String keyword);

    List<PickupSlotRspDTO> listPickupSlots(String shopCode, long locationId, LocalDate date, Integer days, Integer leadMinutes);
}
