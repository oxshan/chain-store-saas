package com.chainstore.platform.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.common.audit.AuditActorType;
import com.chainstore.common.audit.AuditLogEntry;
import com.chainstore.common.audit.AuditLogger;
import com.chainstore.common.audit.AuditTarget;
import com.chainstore.common.error.BizException;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.MerchantStatus;
import com.chainstore.platform.api.PlanResource;
import com.chainstore.platform.api.PlanUsageProvider;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.config.MerchantTokenGuard;
import com.chainstore.platform.convert.MerchantConvert;
import com.chainstore.platform.dto.AuditLogRspDTO;
import com.chainstore.platform.dto.MallShopRspDTO;
import com.chainstore.platform.dto.MerchantChangePlanReqDTO;
import com.chainstore.platform.dto.MerchantDetailRspDTO;
import com.chainstore.platform.dto.MerchantListItemRspDTO;
import com.chainstore.platform.dto.MerchantPageReqDTO;
import com.chainstore.platform.dto.MerchantUsageRspDTO;
import com.chainstore.platform.dto.ShopSetupProgressRspDTO;
import com.chainstore.platform.mapper.MerchantMapper;
import com.chainstore.platform.mapper.PlatAdminMapper;
import com.chainstore.platform.model.Merchant;
import com.chainstore.platform.model.Plan;
import com.chainstore.platform.service.ApplicationService;
import com.chainstore.platform.service.MerchantDirectoryService;
import com.chainstore.platform.service.MerchantService;
import com.chainstore.platform.service.PlanService;
import com.chainstore.platform.service.ShopSetupService;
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
 * 平台后台的商户管理（列表、详情、停用、恢复、改套餐）及 C 端店铺信息查询。
 *
 * <p>「管理员停用」和「套餐到期」是两回事：停用改 {@code status}；到期不改状态，可用性按
 * {@code status = ACTIVE 且 plan_expire_at > 现在} 实时计算，续期后立即恢复（见 {@link MerchantDirectoryService}）。
 */
@Service
public class MerchantServiceImpl implements MerchantService {

    static final String TARGET_MERCHANT = "MERCHANT";
    private static final Map<String, String> SORT_COLUMNS = Map.of(
            "createdAt", "created_at", "planExpireAt", "plan_expire_at", "id", "id");

    private final MerchantMapper merchants;
    private final MerchantDirectoryService directory;
    private final PlanService plans;
    private final ShopSetupService shopSetupService;
    private final PlatAdminMapper admins;
    private final List<PlanUsageProvider> usageProviders;
    private final MerchantTokenGuard tokenGuard;
    private final AuditLogger audit;
    private final Clock clock;

    public MerchantServiceImpl(
            MerchantMapper merchants,
            MerchantDirectoryService directory,
            PlanService plans,
            ShopSetupService shopSetupService,
            PlatAdminMapper admins,
            List<PlanUsageProvider> usageProviders,
            MerchantTokenGuard tokenGuard,
            AuditLogger audit,
            Clock clock) {
        this.merchants = merchants;
        this.directory = directory;
        this.plans = plans;
        this.shopSetupService = shopSetupService;
        this.admins = admins;
        this.usageProviders = usageProviders;
        this.tokenGuard = tokenGuard;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    public PageResult<MerchantListItemRspDTO> page(MerchantPageReqDTO query) {
        String keyword = query.getKeyword() == null ? "" : query.getKeyword().trim();
        IPage<Merchant> page = merchants.selectMerchantPage(
                query.toPage(SORT_COLUMNS, SortOrder.desc("id")),
                query.getStatus(),
                query.getPlanId(),
                keyword.isEmpty() ? null : keyword);
        Map<Long, Plan> planById = plans.byIds(page.getRecords().stream()
                .map(Merchant::getPlanId)
                .filter(Objects::nonNull)
                .distinct()
                .toList());
        return PageResult.of(page, m -> MerchantConvert.toListItemRsp(
                m, planById.get(m.getPlanId()), directory.isPlanExpired(m)));
    }

    @Override
    public MerchantDetailRspDTO detail(long id) {
        Merchant merchant = directory.requireById(id);
        Plan plan = merchant.getPlanId() == null ? null : plans.byIds(List.of(merchant.getPlanId())).get(merchant.getPlanId());
        // 用量是别的模块的商户业务数据：在该商户的上下文里问拥有这种资源的模块；还没有模块提供的（商品，F5）为 null
        MerchantUsageRspDTO usage = MerchantUsageRspDTO.builder()
                .locationCount(usage(id, PlanResource.STORES))
                .productCount(usage(id, PlanResource.PRODUCTS))
                .build();
        return MerchantConvert.toDetailRsp(
                merchant, plan, directory.isPlanExpired(merchant), usage, auditLogs(merchant));
    }

    /** 停用：商户后台已签发的 token 全部失效，C 端店铺暂停营业。 */
    @Override
    @Transactional
    public void suspend(long id, String reason) {
        changeStatus(id, MerchantStatus.ACTIVE, MerchantStatus.SUSPENDED);
        tokenGuard.revokeIssuedUntil(id, clock.instant());
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("reason", reason == null || reason.isBlank() ? null : reason.trim());
        audit.record("MERCHANT_SUSPEND", TARGET_MERCHANT, id, detail);
    }

    /** 恢复管理员停用的商户。套餐是否到期是另一回事：到期的商户恢复后 C 端仍暂停营业，续期后立即可用。 */
    @Override
    @Transactional
    public void resume(long id) {
        changeStatus(id, MerchantStatus.SUSPENDED, MerchantStatus.ACTIVE);
        audit.record("MERCHANT_RESUME", TARGET_MERCHANT, id, null);
    }

    /** 更换套餐 / 续期。允许降配：超出新上限的存量门店、商品保留，只是不能再新增（由门店、商品模块按限额校验）。 */
    @Override
    @Transactional
    public void changePlan(long id, MerchantChangePlanReqDTO request) {
        Merchant merchant = directory.requireById(id);
        // 只续期、不换套餐时，即使当前套餐已停用也允许
        Plan target = Objects.equals(merchant.getPlanId(), request.getPlanId())
                ? plans.require(request.getPlanId())
                : plans.requireAssignable(request.getPlanId());
        LocalDateTime now = LocalDateTime.now(clock);
        if (!request.getPlanExpireAt().isAfter(now)) {
            throw new BizException(PlatformErrorCode.PLAN_EXPIRE_AT_INVALID);
        }
        Plan previous = merchant.getPlanId() == null ? null : plans.byIds(List.of(merchant.getPlanId())).get(merchant.getPlanId());
        merchants.updatePlan(id, target.getId(), request.getPlanExpireAt(), now, currentUserId());

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("fromPlanId", merchant.getPlanId() == null ? null : Long.toString(merchant.getPlanId()));
        detail.put("fromPlanName", previous == null ? null : previous.getName());
        detail.put("fromPlanExpireAt", merchant.getPlanExpireAt() == null ? null : merchant.getPlanExpireAt().toString());
        detail.put("toPlanId", Long.toString(target.getId()));
        detail.put("toPlanName", target.getName());
        detail.put("toPlanExpireAt", request.getPlanExpireAt().toString());
        detail.put("toMaxStores", target.getMaxStores());
        detail.put("toMaxProducts", target.getMaxProducts());
        audit.record("MERCHANT_CHANGE_PLAN", TARGET_MERCHANT, id, detail);
    }

    @Override
    public MallShopRspDTO mallShop(String shopCode) {
        MerchantInfo info = directory.requireOpenShop(shopCode);
        ShopSetupProgressRspDTO progress = MerchantContext.callAs(info.id(), shopSetupService::progress);
        return MerchantConvert.toMallShopRsp(info, progress);
    }

    private Integer usage(long merchantId, PlanResource resource) {
        return usageProviders.stream()
                .filter(provider -> provider.resource() == resource)
                .findFirst()
                .map(provider -> MerchantContext.callAs(merchantId, provider::currentUsage))
                .orElse(null);
    }

    private void changeStatus(long id, MerchantStatus from, MerchantStatus to) {
        int updated = merchants.updateStatusIfMatch(id, from, to, LocalDateTime.now(clock), currentUserId());
        if (updated == 0) {
            directory.requireById(id);
            throw new BizException(PlatformErrorCode.MERCHANT_STATUS_CONFLICT);
        }
    }

    /** 商户自身的操作记录 + 它的入驻申请的审核记录。 */
    private List<AuditLogRspDTO> auditLogs(Merchant merchant) {
        List<AuditTarget> targets = new ArrayList<>();
        targets.add(new AuditTarget(TARGET_MERCHANT, merchant.getId()));
        if (merchant.getApplicationId() != null) {
            targets.add(new AuditTarget(ApplicationService.TARGET_APPLICATION, merchant.getApplicationId()));
        }
        List<AuditLogEntry> entries = audit.listPlatformLogs(targets);
        List<Long> adminIds = entries.stream()
                .filter(e -> e.actorType() == AuditActorType.PLATFORM)
                .map(AuditLogEntry::actorId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, String> adminNames = new HashMap<>();
        if (!adminIds.isEmpty()) {
            admins.selectByIds(adminIds).forEach(admin -> adminNames.put(admin.getId(), admin.getName()));
        }
        return entries.stream()
                .map(e -> MerchantConvert.toAuditLogRsp(
                        e, e.actorType() == AuditActorType.PLATFORM ? adminNames.get(e.actorId()) : null))
                .toList();
    }

    private static Long currentUserId() {
        return LoginUser.current().map(LoginUser::userId).orElse(null);
    }
}
