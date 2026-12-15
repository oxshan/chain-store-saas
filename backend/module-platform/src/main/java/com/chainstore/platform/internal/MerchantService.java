package com.chainstore.platform.internal;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.common.audit.AuditActorType;
import com.chainstore.common.audit.AuditLogEntry;
import com.chainstore.common.audit.AuditLogger;
import com.chainstore.common.audit.AuditTarget;
import com.chainstore.common.error.BizException;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.platform.api.MerchantStatus;
import com.chainstore.platform.api.PlanResource;
import com.chainstore.platform.api.PlanUsageProvider;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.internal.PlatformDtos.AuditLogView;
import com.chainstore.platform.internal.PlatformDtos.ChangePlanRequest;
import com.chainstore.platform.internal.PlatformDtos.MerchantDetail;
import com.chainstore.platform.internal.PlatformDtos.MerchantListItem;
import com.chainstore.platform.internal.PlatformDtos.MerchantQuery;
import com.chainstore.platform.internal.PlatformDtos.MerchantUsage;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 平台后台的商户管理：列表、详情、停用、恢复、改套餐。
 *
 * <p>「管理员停用」和「套餐到期」是两回事：停用改 {@code status}；到期不改状态，可用性按
 * {@code status = ACTIVE 且 plan_expire_at > 现在} 实时计算，续期后立即恢复（见 {@link MerchantDirectory}）。
 */
@Service
class MerchantService {

    static final String TARGET_MERCHANT = "MERCHANT";
    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "createdAt", "created_at", "planExpireAt", "plan_expire_at", "id", "id");

    private final MerchantMapper merchants;
    private final MerchantDirectory directory;
    private final PlanService plans;
    private final PlatAdminMapper admins;
    private final List<PlanUsageProvider> usageProviders;
    private final MerchantTokenGuard tokenGuard;
    private final AuditLogger audit;
    private final Clock clock;

    MerchantService(MerchantMapper merchants, MerchantDirectory directory, PlanService plans, PlatAdminMapper admins,
            List<PlanUsageProvider> usageProviders, MerchantTokenGuard tokenGuard, AuditLogger audit, Clock clock) {
        this.merchants = merchants;
        this.directory = directory;
        this.plans = plans;
        this.admins = admins;
        this.usageProviders = usageProviders;
        this.tokenGuard = tokenGuard;
        this.audit = audit;
        this.clock = clock;
    }

    PageResult<MerchantListItem> page(MerchantQuery query) {
        String keyword = query.getKeyword() == null ? "" : query.getKeyword().trim();
        LambdaQueryWrapper<Merchant> where = Wrappers.<Merchant>lambdaQuery()
                .eq(query.getStatus() != null, Merchant::getStatus, query.getStatus())
                .eq(query.getPlanId() != null, Merchant::getPlanId, query.getPlanId())
                .and(!keyword.isEmpty(), w -> w.like(Merchant::getName, keyword).or().like(Merchant::getShopCode, keyword));
        Page<Merchant> page = merchants.selectPage(query.toPage(SORT_COLUMNS, SortOrder.desc("id")), where);
        Map<Long, Plan> planById = plans.byIds(page.getRecords().stream().map(Merchant::getPlanId).filter(Objects::nonNull)
                .distinct().toList());
        return PageResult.of(page, m -> {
            Plan plan = planById.get(m.getPlanId());
            return new MerchantListItem(m.getId(), m.getName(), m.getShopCode(), m.getBusinessMode(), m.getInventoryMode(),
                    m.getPlanId(), plan == null ? null : plan.getName(), m.getPlanExpireAt(), directory.isPlanExpired(m),
                    m.getStatus(), m.getCreatedAt());
        });
    }

    MerchantDetail detail(long id) {
        Merchant m = directory.requireById(id);
        Plan plan = m.getPlanId() == null ? null : plans.byIds(List.of(m.getPlanId())).get(m.getPlanId());
        // 用量是别的模块的商户业务数据：在该商户的上下文里问拥有这种资源的模块；还没有模块提供的（商品，F5）为 null
        Integer locationCount = usage(id, PlanResource.STORES);
        Integer productCount = usage(id, PlanResource.PRODUCTS);
        return new MerchantDetail(m.getId(), m.getName(), m.getShopCode(), m.getBusinessMode(), m.getInventoryMode(),
                Boolean.TRUE.equals(m.getInventoryModeLocked()), Boolean.TRUE.equals(m.getExpressEnabled()),
                Boolean.TRUE.equals(m.getPickupEnabled()), m.getPlanId(), plan == null ? null : plan.getName(),
                plan == null ? null : plan.getMaxStores(), plan == null ? null : plan.getMaxProducts(), m.getPlanExpireAt(),
                directory.isPlanExpired(m), m.getStatus(), m.getWxSubMchid(), m.getApplicationId(), m.getCreatedAt(),
                new MerchantUsage(locationCount, productCount), auditLogs(m));
    }

    /** 停用：商户后台已签发的 token 全部失效，C 端店铺暂停营业。 */
    @Transactional
    void suspend(long id, String reason) {
        changeStatus(id, MerchantStatus.ACTIVE, MerchantStatus.SUSPENDED);
        tokenGuard.revokeIssuedUntil(id, clock.instant());
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("reason", reason == null || reason.isBlank() ? null : reason.trim());
        audit.record("MERCHANT_SUSPEND", TARGET_MERCHANT, id, detail);
    }

    /** 恢复管理员停用的商户。套餐是否到期是另一回事：到期的商户恢复后 C 端仍暂停营业，续期后立即可用。 */
    @Transactional
    void resume(long id) {
        changeStatus(id, MerchantStatus.SUSPENDED, MerchantStatus.ACTIVE);
        audit.record("MERCHANT_RESUME", TARGET_MERCHANT, id, null);
    }

    /** 更换套餐 / 续期。允许降配：超出新上限的存量门店、商品保留，只是不能再新增（由门店、商品模块按限额校验）。 */
    @Transactional
    void changePlan(long id, ChangePlanRequest request) {
        Merchant merchant = directory.requireById(id);
        // 只续期、不换套餐时，即使当前套餐已停用也允许
        Plan target = Objects.equals(merchant.getPlanId(), request.planId())
                ? plans.require(request.planId()) : plans.requireAssignable(request.planId());
        if (!request.planExpireAt().isAfter(LocalDateTime.now(clock))) {
            throw new BizException(PlatformErrorCode.PLAN_EXPIRE_AT_INVALID);
        }
        Plan previous = merchant.getPlanId() == null ? null : plans.byIds(List.of(merchant.getPlanId())).get(merchant.getPlanId());
        merchants.update(new Merchant(), Wrappers.<Merchant>lambdaUpdate()
                .set(Merchant::getPlanId, target.getId())
                .set(Merchant::getPlanExpireAt, request.planExpireAt())
                .eq(Merchant::getId, id));

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("fromPlanId", merchant.getPlanId() == null ? null : Long.toString(merchant.getPlanId()));
        detail.put("fromPlanName", previous == null ? null : previous.getName());
        detail.put("fromPlanExpireAt", merchant.getPlanExpireAt() == null ? null : merchant.getPlanExpireAt().toString());
        detail.put("toPlanId", Long.toString(target.getId()));
        detail.put("toPlanName", target.getName());
        detail.put("toPlanExpireAt", request.planExpireAt().toString());
        detail.put("toMaxStores", target.getMaxStores());
        detail.put("toMaxProducts", target.getMaxProducts());
        audit.record("MERCHANT_CHANGE_PLAN", TARGET_MERCHANT, id, detail);
    }

    private Integer usage(long merchantId, PlanResource resource) {
        return usageProviders.stream().filter(provider -> provider.resource() == resource).findFirst()
                .map(provider -> MerchantContext.callAs(merchantId, provider::currentUsage)).orElse(null);
    }

    private void changeStatus(long id, MerchantStatus from, MerchantStatus to) {
        int updated = merchants.update(new Merchant(), Wrappers.<Merchant>lambdaUpdate()
                .set(Merchant::getStatus, to)
                .eq(Merchant::getId, id)
                .eq(Merchant::getStatus, from));
        if (updated == 0) {
            directory.requireById(id);
            throw new BizException(PlatformErrorCode.MERCHANT_STATUS_CONFLICT);
        }
    }

    /** 商户自身的操作记录 + 它的入驻申请的审核记录。 */
    private List<AuditLogView> auditLogs(Merchant merchant) {
        List<AuditTarget> targets = new ArrayList<>();
        targets.add(new AuditTarget(TARGET_MERCHANT, merchant.getId()));
        if (merchant.getApplicationId() != null) {
            targets.add(new AuditTarget(ApplicationService.TARGET_APPLICATION, merchant.getApplicationId()));
        }
        List<AuditLogEntry> entries = audit.listPlatformLogs(targets);
        List<Long> adminIds = entries.stream().filter(e -> e.actorType() == AuditActorType.PLATFORM)
                .map(AuditLogEntry::actorId).filter(Objects::nonNull).distinct().toList();
        Map<Long, String> adminNames = new HashMap<>();
        if (!adminIds.isEmpty()) {
            admins.selectByIds(adminIds).forEach(admin -> adminNames.put(admin.getId(), admin.getName()));
        }
        return entries.stream().map(e -> new AuditLogView(e.id(), e.actorType().name(), e.actorId(),
                e.actorType() == AuditActorType.PLATFORM ? adminNames.get(e.actorId()) : null, e.action(), e.detail(),
                e.createdAt())).toList();
    }
}
