package com.chainstore.platform.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.common.error.BizException;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.bo.PlanMerchantCountBO;
import com.chainstore.platform.convert.PlanConvert;
import com.chainstore.platform.dto.PlanPageReqDTO;
import com.chainstore.platform.dto.PlanRspDTO;
import com.chainstore.platform.dto.PlanSaveReqDTO;
import com.chainstore.platform.enums.EnableStatus;
import com.chainstore.platform.mapper.MerchantMapper;
import com.chainstore.platform.mapper.PlanMapper;
import com.chainstore.platform.model.Plan;
import com.chainstore.platform.service.PlanService;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 套餐管理实现。 */
@Service
public class PlanServiceImpl implements PlanService {

    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "createdAt", "created_at", "maxStores", "max_stores", "maxProducts", "max_products", "id", "id");

    private final PlanMapper plans;
    private final MerchantMapper merchants;

    public PlanServiceImpl(PlanMapper plans, MerchantMapper merchants) {
        this.plans = plans;
        this.merchants = merchants;
    }

    @Override
    public PageResult<PlanRspDTO> page(PlanPageReqDTO query) {
        IPage<Plan> page = plans.selectPlanPage(query.toPage(SORT_COLUMNS, SortOrder.asc("id")), query.getStatus());
        Map<Long, Integer> counts = merchantCounts(page.getRecords().stream().map(Plan::getId).toList());
        return PageResult.of(page, plan -> PlanConvert.toRsp(plan, counts.getOrDefault(plan.getId(), 0)));
    }

    @Override
    @Transactional
    public PlanRspDTO create(PlanSaveReqDTO request) {
        Plan plan = new Plan();
        PlanConvert.applySaveReq(plan, request);
        plan.setStatus(request.getStatus() == null ? EnableStatus.ACTIVE : request.getStatus());
        plans.insert(plan);
        return PlanConvert.toRsp(plans.selectById(plan.getId()), 0);
    }

    @Override
    @Transactional
    public PlanRspDTO update(long id, PlanSaveReqDTO request) {
        Plan plan = require(id);
        PlanConvert.applySaveReq(plan, request);
        if (request.getStatus() != null) {
            plan.setStatus(request.getStatus());
        }
        plans.updateById(plan);
        return view(id);
    }

    /** 停用后已在用的商户不受影响，只是不能再分配给商户。 */
    @Override
    @Transactional
    public PlanRspDTO changeStatus(long id, EnableStatus status) {
        Plan plan = require(id);
        plan.setStatus(status);
        plans.updateById(plan);
        return view(id);
    }

    @Override
    public Plan require(long id) {
        Plan plan = plans.selectById(id);
        if (plan == null) {
            throw new BizException(PlatformErrorCode.PLAN_NOT_FOUND);
        }
        return plan;
    }

    @Override
    public Plan requireAssignable(long id) {
        Plan plan = require(id);
        if (plan.getStatus() != EnableStatus.ACTIVE) {
            throw new BizException(PlatformErrorCode.PLAN_DISABLED);
        }
        return plan;
    }

    @Override
    public Map<Long, Plan> byIds(Collection<Long> ids) {
        Map<Long, Plan> result = new HashMap<>();
        if (!ids.isEmpty()) {
            plans.selectByIds(ids).forEach(plan -> result.put(plan.getId(), plan));
        }
        return result;
    }

    private PlanRspDTO view(long id) {
        return PlanConvert.toRsp(plans.selectById(id), merchantCounts(List.of(id)).getOrDefault(id, 0));
    }

    private Map<Long, Integer> merchantCounts(List<Long> planIds) {
        Map<Long, Integer> counts = new HashMap<>();
        if (planIds.isEmpty()) {
            return counts;
        }
        for (PlanMerchantCountBO row : merchants.countByPlanIds(planIds)) {
            counts.put(row.getPlanId(), row.getCnt());
        }
        return counts;
    }
}
