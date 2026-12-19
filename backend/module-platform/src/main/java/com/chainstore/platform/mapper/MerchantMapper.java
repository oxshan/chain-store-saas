package com.chainstore.platform.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantStatus;
import com.chainstore.platform.bo.PlanMerchantCountBO;
import com.chainstore.platform.model.Merchant;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 商户 Mapper（{@code plat_merchant} 为平台级表）。 */
@Mapper
public interface MerchantMapper extends BaseMapper<Merchant> {

    Merchant selectByShopCode(@Param("shopCode") String shopCode);

    IPage<Merchant> selectMerchantPage(
            Page<Merchant> page,
            @Param("status") MerchantStatus status,
            @Param("planId") Long planId,
            @Param("keyword") String keyword);

    List<PlanMerchantCountBO> countByPlanIds(@Param("planIds") List<Long> planIds);

    int updateStatusIfMatch(
            @Param("id") long id,
            @Param("fromStatus") MerchantStatus fromStatus,
            @Param("toStatus") MerchantStatus toStatus,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);

    int updatePlan(
            @Param("id") long id,
            @Param("planId") Long planId,
            @Param("planExpireAt") LocalDateTime planExpireAt,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);

    int updateFulfillment(
            @Param("id") long id,
            @Param("expressEnabled") boolean expressEnabled,
            @Param("pickupEnabled") boolean pickupEnabled,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);

    int lockInventoryMode(
            @Param("id") long id,
            @Param("inventoryMode") InventoryMode inventoryMode,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);
}
