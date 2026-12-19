package com.chainstore.platform.convert;

import com.chainstore.common.audit.AuditLogEntry;
import com.chainstore.platform.api.CurrentMerchant;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.ShopRef;
import com.chainstore.platform.dto.AuditLogRspDTO;
import com.chainstore.platform.dto.MallShopRspDTO;
import com.chainstore.platform.dto.MerchantDetailRspDTO;
import com.chainstore.platform.dto.MerchantListItemRspDTO;
import com.chainstore.platform.dto.MerchantUsageRspDTO;
import com.chainstore.platform.dto.ShopSetupProgressRspDTO;
import com.chainstore.platform.dto.ShopSetupStoreSummaryRspDTO;
import com.chainstore.platform.model.Merchant;
import com.chainstore.platform.model.Plan;
import java.util.List;

/** 商户实体、跨模块 API 对象与控制器 DTO 转换。 */
public final class MerchantConvert {

    private MerchantConvert() {
    }

    public static MerchantInfo toInfo(Merchant merchant, boolean available) {
        return new MerchantInfo(
                merchant.getId(),
                merchant.getShopCode(),
                merchant.getName(),
                merchant.getLogoKey(),
                merchant.getBusinessMode(),
                merchant.getInventoryMode(),
                Boolean.TRUE.equals(merchant.getInventoryModeLocked()),
                Boolean.TRUE.equals(merchant.getExpressEnabled()),
                Boolean.TRUE.equals(merchant.getPickupEnabled()),
                merchant.getStatus(),
                merchant.getPlanExpireAt(),
                available);
    }

    public static CurrentMerchant toCurrentMerchant(Merchant merchant) {
        return new CurrentMerchant(
                merchant.getId(),
                merchant.getShopCode(),
                merchant.getName(),
                merchant.getBusinessMode());
    }

    public static ShopRef toShopRef(Merchant merchant, boolean available) {
        return new ShopRef(merchant.getId(), merchant.getShopCode(), merchant.getName(), available);
    }

    public static MerchantListItemRspDTO toListItemRsp(Merchant merchant, Plan plan, boolean planExpired) {
        return MerchantListItemRspDTO.builder()
                .id(merchant.getId())
                .name(merchant.getName())
                .shopCode(merchant.getShopCode())
                .businessMode(merchant.getBusinessMode())
                .inventoryMode(merchant.getInventoryMode())
                .planId(merchant.getPlanId())
                .planName(plan == null ? null : plan.getName())
                .planExpireAt(merchant.getPlanExpireAt())
                .planExpired(planExpired)
                .status(merchant.getStatus())
                .createdAt(merchant.getCreatedAt())
                .build();
    }

    public static MerchantDetailRspDTO toDetailRsp(
            Merchant merchant,
            Plan plan,
            boolean planExpired,
            MerchantUsageRspDTO usage,
            List<AuditLogRspDTO> auditLogs) {
        return MerchantDetailRspDTO.builder()
                .id(merchant.getId())
                .name(merchant.getName())
                .shopCode(merchant.getShopCode())
                .businessMode(merchant.getBusinessMode())
                .inventoryMode(merchant.getInventoryMode())
                .inventoryModeLocked(Boolean.TRUE.equals(merchant.getInventoryModeLocked()))
                .expressEnabled(Boolean.TRUE.equals(merchant.getExpressEnabled()))
                .pickupEnabled(Boolean.TRUE.equals(merchant.getPickupEnabled()))
                .planId(merchant.getPlanId())
                .planName(plan == null ? null : plan.getName())
                .maxStores(plan == null ? null : plan.getMaxStores())
                .maxProducts(plan == null ? null : plan.getMaxProducts())
                .planExpireAt(merchant.getPlanExpireAt())
                .planExpired(planExpired)
                .status(merchant.getStatus())
                .wxSubMchid(merchant.getWxSubMchid())
                .applicationId(merchant.getApplicationId())
                .createdAt(merchant.getCreatedAt())
                .usage(usage)
                .auditLogs(auditLogs)
                .build();
    }

    public static AuditLogRspDTO toAuditLogRsp(AuditLogEntry entry, String actorName) {
        return AuditLogRspDTO.builder()
                .id(entry.id())
                .actorType(entry.actorType().name())
                .actorId(entry.actorId())
                .actorName(actorName)
                .action(entry.action())
                .detail(entry.detail())
                .createdAt(entry.createdAt())
                .build();
    }

    public static MallShopRspDTO toMallShopRsp(MerchantInfo info, ShopSetupProgressRspDTO progress) {
        ShopSetupStoreSummaryRspDTO primary = progress.getPrimaryStore();
        return MallShopRspDTO.builder()
                .shopCode(info.shopCode())
                .name(info.name())
                .businessMode(info.businessMode())
                .expressEnabled(info.expressEnabled())
                .pickupEnabled(info.pickupEnabled())
                .setupCompleted(progress.isCompleted())
                .logoUrl(progress.getLogoUrl())
                .contactPhone(primary == null ? null : primary.getPhone())
                .contactAddress(primary == null ? null : primary.getAddress())
                .build();
    }
}
