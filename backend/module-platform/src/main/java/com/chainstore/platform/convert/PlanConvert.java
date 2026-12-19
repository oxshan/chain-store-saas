package com.chainstore.platform.convert;

import com.chainstore.platform.dto.PlanRspDTO;
import com.chainstore.platform.dto.PlanSaveReqDTO;
import com.chainstore.platform.model.Plan;

/** 套餐实体与 DTO 转换。 */
public final class PlanConvert {

    private PlanConvert() {
    }

    public static PlanRspDTO toRsp(Plan plan, int merchantCount) {
        return PlanRspDTO.builder()
                .id(plan.getId())
                .name(plan.getName())
                .maxStores(plan.getMaxStores())
                .maxProducts(plan.getMaxProducts())
                .status(plan.getStatus())
                .merchantCount(merchantCount)
                .createdAt(plan.getCreatedAt())
                .build();
    }

    public static void applySaveReq(Plan plan, PlanSaveReqDTO request) {
        plan.setName(request.getName().trim());
        plan.setMaxStores(request.getMaxStores());
        plan.setMaxProducts(request.getMaxProducts());
    }
}
