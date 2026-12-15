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
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.internal.PlatformDtos.AuditLogView;
import com.chainstore.platform.internal.PlatformDtos.ChangePlanRequest;
import com.chainstore.platform.internal.PlatformDtos.MerchantDetail;
import com.chainstore.platform.internal.PlatformDtos.MerchantListItem;
import com.chainstore.platform.internal.PlatformDtos.MerchantQuery;
import com.chainstore.platform.internal.PlatformDtos.MerchantUsage;
import com.chainstore.store.api.StoreLocationApi;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** 平台后台的商户管理：列表、详情、停用、恢复、改套餐，以及套餐到期的每日处理。 */
@Service
public class MerchantService {

    static final String TARGET_MERCHANT = "MERCHANT";
    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "createdAt", "created_at", "planExpireAt", "plan_expire_at", "id", "id");

    private final MerchantMapper merchants;
    private final MerchantDirectory directory;
    private final PlanService plans;
    private final PlatAdminMapper admins;
    private final StoreLocationApi storeLocations;
    private final MerchantTokenGuard tokenGuard;
    private final AuditLogger audit;
    private final TransactionTemplate transactions;
    private final Clock clock;

    MerchantService(MerchantMapper merchants, MerchantDirectory directory, PlanService plans, PlatAdminMapper admins,
            StoreLocationApi storeLocations, MerchantTokenGuard tokenGuard, AuditLogger audit,
            PlatformTransactionManager transactionManager, Clock clock) {
        this.merchants = merchants;
        this.directory = directory;
        this.plans = plans;
        this.admins = admins;
        this.storeLocations = storeLocations;
        this.tokenGuard = tokenGuard;
        this.audit = audit;
        this.transactions = new TransactionTemplate(transactionManager);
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
        // 门店是商户业务表，在该商户的上下文里通过门店模块的 api 统计；商品模块（F5）上线后补 productCount
        int locationCount = MerchantContext.callAs(id, storeLocations::countLocations);
        return new MerchantDetail(m.getId(), m.getName(), m.getShopCode(), m.getBusinessMode(), m.getInventoryMode(),
                Boolean.TRUE.equals(m.getInventoryModeLocked()), Boolean.TRUE.equals(m.getExpressEnabled()),
                Boolean.TRUE.equals(m.getPickupEnabled()), m.getPlanId(), plan == null ? null : plan.getName(),
                plan == null ? null : plan.getMaxStores(), plan == null ? null : plan.getMaxProducts(), m.getPlanExpireAt(),
                directory.isPlanExpired(m), m.getStatus(), m.getWxSubMchid(), m.getApplicationId(), m.getCreatedAt(),
                new MerchantUsage(locationCount, null), auditLogs(m));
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

    /** 恢复：套餐已到期的要先续期（改套餐）。 */
    @Transactional
    void resume(long id) {
        Merchant merchant = directory.requireById(id);
        if (directory.isPlanExpired(merchant)) {
            throw new BizException(PlatformErrorCode.PLAN_EXPIRED);
        }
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

    /**
     * 每日任务：把套餐已到期且仍为正常状态的商户置为停用。
     *
     * @return 本次停用的商户数
     */
    public int suspendExpired() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<Merchant> expired = merchants.selectList(Wrappers.<Merchant>lambdaQuery()
                .select(Merchant::getId, Merchant::getPlanExpireAt)
                .eq(Merchant::getStatus, MerchantStatus.ACTIVE)
                .le(Merchant::getPlanExpireAt, now));
        int suspended = 0;
        for (Merchant merchant : expired) {
            // 一个商户一个事务，某个商户失败不影响其他商户
            if (Boolean.TRUE.equals(transactions.execute(status -> suspendIfExpired(merchant.getId(), now)))) {
                suspended++;
            }
        }
        return suspended;
    }

    /** 条件更新保证刚被续期或已被停用的商户不受影响。 */
    private boolean suspendIfExpired(long id, LocalDateTime now) {
        int updated = merchants.update(new Merchant(), Wrappers.<Merchant>lambdaUpdate()
                .set(Merchant::getStatus, MerchantStatus.SUSPENDED)
                .eq(Merchant::getId, id)
                .eq(Merchant::getStatus, MerchantStatus.ACTIVE)
                .le(Merchant::getPlanExpireAt, now));
        if (updated == 0) {
            return false;
        }
        tokenGuard.revokeIssuedUntil(id, clock.instant());
        audit.record("MERCHANT_PLAN_EXPIRED", TARGET_MERCHANT, id, Map.of("checkedAt", now.toString()));
        return true;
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
