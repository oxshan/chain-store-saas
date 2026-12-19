package com.chainstore.fulfillment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.fulfillment.model.PickupCode;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 自提核销码 Mapper（多租户插件自动注入 merchant_id）。 */
@Mapper
public interface PickupCodeMapper extends BaseMapper<PickupCode> {

    PickupCode selectByShopOrderId(@Param("shopOrderId") Long shopOrderId);

    /** 当前读（FOR UPDATE），用于在并发插入触发唯一键冲突时绕过 REPEATABLE READ 快照与一级缓存读取已提交核销码。 */
    PickupCode selectByShopOrderIdForUpdate(@Param("shopOrderId") Long shopOrderId);

    PickupCode selectByCode(@Param("code") String code);

    /** 当前读（FOR UPDATE），用于在 CAS 核销失败时绕过 REPEATABLE READ 快照读取实时状态。 */
    PickupCode selectByIdForUpdate(@Param("id") Long id);

    int casVerify(
            @Param("id") Long id,
            @Param("verifiedBy") Long verifiedBy,
            @Param("verifiedAt") LocalDateTime verifiedAt,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);

    int voidByShopOrderId(
            @Param("shopOrderId") Long shopOrderId,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);

    IPage<PickupCode> selectVerifiedPage(
            IPage<PickupCode> page,
            @Param("locationIds") List<Long> locationIds,
            @Param("verifiedFrom") LocalDateTime verifiedFrom,
            @Param("verifiedTo") LocalDateTime verifiedTo);
}
