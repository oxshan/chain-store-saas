package com.chainstore.marketing.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 用户优惠券（mkt_member_coupon）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mkt_member_coupon")
public class MemberCoupon extends MerchantEntity {

    private Long templateId;
    private Long customerId;
    private Long memberId;
    private String status;
    private LocalDateTime validStart;
    private LocalDateTime validEnd;
    private Long shopOrderId;
    private LocalDateTime usedAt;
}
