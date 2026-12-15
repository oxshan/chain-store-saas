package com.chainstore.platform.mapper;

import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.internal.Merchant;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 开店初始化引导专用的商户读写 Mapper（plat_merchant，平台级表，按 token 解析出的主键访问）。 */
@Mapper
public interface ShopSetupMerchantMapper {

    Merchant selectActiveById(@Param("id") long id);

    int updateBusinessInfo(
            @Param("id") long id,
            @Param("name") String name,
            @Param("logoKey") String logoKey,
            @Param("updatedAt") LocalDateTime updatedAt);

    int lockInventoryMode(
            @Param("id") long id,
            @Param("inventoryMode") InventoryMode inventoryMode,
            @Param("updatedAt") LocalDateTime updatedAt);

    int updateFulfillment(
            @Param("id") long id,
            @Param("expressEnabled") boolean expressEnabled,
            @Param("pickupEnabled") boolean pickupEnabled,
            @Param("updatedAt") LocalDateTime updatedAt);
}
