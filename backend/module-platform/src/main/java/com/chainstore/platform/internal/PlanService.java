package com.chainstore.platform.internal;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.common.error.BizException;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.internal.PlatformDtos.PlanQuery;
import com.chainstore.platform.internal.PlatformDtos.PlanRequest;
import com.chainstore.platform.internal.PlatformDtos.PlanView;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class PlanService {

    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "createdAt", "created_at", "maxStores", "max_stores", "maxProducts", "max_products", "id", "id");

    private final PlanMapper plans;
    private final MerchantMapper merchants;

    PlanService(PlanMapper plans, MerchantMapper merchants) {
        this.plans = plans;
        this.merchants = merchants;
    }

    PageResult<PlanView> page(PlanQuery query) {
        Page<Plan> page = plans.selectPage(query.toPage(SORT_COLUMNS, SortOrder.asc("id")),
                Wrappers.<Plan>lambdaQuery().eq(query.getStatus() != null, Plan::getStatus, query.getStatus()));
        Map<Long, Integer> counts = merchantCounts(page.getRecords().stream().map(Plan::getId).toList());
        return PageResult.of(page, plan -> PlanView.of(plan, counts.getOrDefault(plan.getId(), 0)));
    }

    @Transactional
    PlanView create(PlanRequest request) {
        Plan plan = new Plan();
        apply(plan, request);
        plan.setStatus(request.status() == null ? EnableStatus.ACTIVE : request.status());
        plans.insert(plan);
        return PlanView.of(plans.selectById(plan.getId()), 0);
    }

    @Transactional
    PlanView update(long id, PlanRequest request) {
        Plan plan = require(id);
        apply(plan, request);
        if (request.status() != null) {
            plan.setStatus(request.status());
        }
        plans.updateById(plan);
        return view(id);
    }

    /** 停用后已在用的商户不受影响，只是不能再分配给商户。 */
    @Transactional
    PlanView changeStatus(long id, EnableStatus status) {
        Plan plan = require(id);
        plan.setStatus(status);
        plans.updateById(plan);
        return view(id);
    }

    Plan require(long id) {
        Plan plan = plans.selectById(id);
        if (plan == null) {
            throw new BizException(PlatformErrorCode.PLAN_NOT_FOUND);
        }
        return plan;
    }

    /** 分配给商户时用：必须存在且启用。 */
    Plan requireAssignable(long id) {
        Plan plan = require(id);
        if (plan.getStatus() != EnableStatus.ACTIVE) {
            throw new BizException(PlatformErrorCode.PLAN_DISABLED);
        }
        return plan;
    }

    Map<Long, Plan> byIds(Collection<Long> ids) {
        Map<Long, Plan> result = new HashMap<>();
        if (!ids.isEmpty()) {
            plans.selectByIds(ids).forEach(plan -> result.put(plan.getId(), plan));
        }
        return result;
    }

    private PlanView view(long id) {
        return PlanView.of(plans.selectById(id), merchantCounts(List.of(id)).getOrDefault(id, 0));
    }

    private Map<Long, Integer> merchantCounts(List<Long> planIds) {
        Map<Long, Integer> counts = new HashMap<>();
        if (planIds.isEmpty()) {
            return counts;
        }
        merchants.selectMaps(Wrappers.<Merchant>query().select("plan_id AS planId", "COUNT(*) AS cnt")
                        .in("plan_id", planIds).groupBy("plan_id"))
                .forEach(row -> counts.put(((Number) row.get("planId")).longValue(), ((Number) row.get("cnt")).intValue()));
        return counts;
    }

    private static void apply(Plan plan, PlanRequest request) {
        plan.setName(request.name().trim());
        plan.setMaxStores(request.maxStores());
        plan.setMaxProducts(request.maxProducts());
    }
}
