package com.chainstore.store.service;

import com.chainstore.store.dto.PickupBlackoutCreateReqDTO;
import com.chainstore.store.dto.PickupBlackoutRspDTO;
import com.chainstore.store.dto.PickupSlotRuleRspDTO;
import com.chainstore.store.dto.PickupSlotRulesSaveReqDTO;
import java.util.List;

/** 商户后台门店自提时段规则与不可预约日期配置服务。 */
public interface PickupSlotConfigService {

    List<PickupSlotRuleRspDTO> listRules(long locationId);

    List<PickupSlotRuleRspDTO> saveRules(long locationId, PickupSlotRulesSaveReqDTO request);

    List<PickupBlackoutRspDTO> listBlackouts(long locationId);

    PickupBlackoutRspDTO createBlackout(long locationId, PickupBlackoutCreateReqDTO request);

    void deleteBlackout(long locationId, long blackoutId);
}
