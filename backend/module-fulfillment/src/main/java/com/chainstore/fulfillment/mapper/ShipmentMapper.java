package com.chainstore.fulfillment.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.fulfillment.model.Shipment;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 包裹 Mapper（多租户插件自动注入 merchant_id）。 */
@Mapper
public interface ShipmentMapper extends BaseMapper<Shipment> {

    Integer selectMaxPackageSeq(
            @Param("shopOrderId") Long shopOrderId,
            @Param("shipmentType") String shipmentType);

    List<Shipment> selectByShopOrderId(@Param("shopOrderId") Long shopOrderId);

    Shipment selectReturn(@Param("afterSaleId") long afterSaleId, @Param("forUpdate") boolean forUpdate);

    Integer selectLastReturnSeqForUpdate(@Param("shopOrderId") long shopOrderId);

    Long selectWaybillIdForUpdate(@Param("companyCode") String companyCode, @Param("waybillNo") String waybillNo);

    Shipment selectByIdForUpdate(@Param("id") Long id);

    int markTrackSubscribed(
            @Param("id") Long id,
            @Param("updatedAt") LocalDateTime updatedAt);

    int updateTrackStatus(
            @Param("id") Long id,
            @Param("trackState") String trackState,
            @Param("trackStateName") String trackStateName,
            @Param("lastTrackAt") LocalDateTime lastTrackAt,
            @Param("signedAt") LocalDateTime signedAt,
            @Param("updatedAt") LocalDateTime updatedAt);

    /**
     * 按公司和运单号只读反查，供回调定位唯一商户及轨迹入库事务复核唯一归属。
     * 只需区分零个、一个和多个匹配，事务内共享锁防止复核后并发插入同号包裹。
     */
    @InterceptorIgnore(tenantLine = "true")
    List<Shipment> selectByCompanyAndWaybillAcrossMerchants(
            @Param("companyCode") String companyCode,
            @Param("waybillNo") String waybillNo);
}
