package com.chainstore.inventory.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.inventory.api.dto.StockBizType;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 库存流水（{@code inv_stock_ledger}，商户业务表，只增不改不删）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("inv_stock_ledger")
public class StockLedger extends MerchantEntity {

    /** 库存点 ID */
    private Long locationId;

    /** SKU ID */
    private Long skuId;

    /** 变动数量（正入负出） */
    private Integer changeQty;

    /** 变动后可售余额 */
    private Integer balanceAfter;

    /** 业务类型 */
    private StockBizType bizType;

    /** 业务单号（订单号 / 售后单号 / 手工单号） */
    private String bizNo;

    /** 变动原因 */
    private String reason;

    /** 操作员工 ID（系统操作为 null） */
    private Long operatorId;
}
