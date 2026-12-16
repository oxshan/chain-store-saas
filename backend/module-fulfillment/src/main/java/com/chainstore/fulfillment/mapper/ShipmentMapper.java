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
     * 快递 100 异步回调入口尚无商户上下文，按 {@code (company_code, waybill_no)} 只读反查命中包裹列表，
     * 查到后逐个切入 {@code MerchantContext.runAs(shipment.getMerchantId(), ...)} 处理轨迹入库。
     */
    @InterceptorIgnore(tenantLine = "true")
    List<Shipment> selectByCompanyAndWaybillAcrossMerchants(
            @Param("companyCode") String companyCode,
            @Param("waybillNo") String waybillNo);
}
