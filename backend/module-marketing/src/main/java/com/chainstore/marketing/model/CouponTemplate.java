package com.chainstore.marketing.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 优惠券模板（mkt_coupon_template）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mkt_coupon_template")
public class CouponTemplate extends MerchantEntity {

    private String name;
    private String type;
    private Long thresholdAmount;
    private Long discountAmount;
    private Integer discountRate;
    private Long maxDiscountAmount;
    private String storeScope;
    private String productScope;
    private String validType;
    private LocalDateTime validStart;
    private LocalDateTime validEnd;
    private Integer validDays;
    private Integer totalQty;
    private Integer issuedQty;
    private Integer perCustomerLimit;
    private String status;
}
