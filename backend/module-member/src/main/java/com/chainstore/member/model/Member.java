package com.chainstore.member.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.chainstore.common.data.MerchantEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 会员（mbr_member，商户业务表；PRD R6：会员属于商户，同一顾客在不同商户是不同会员）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mbr_member")
public class Member extends MerchantEntity {

    private Long customerId;
    private Integer pointsBalance;
    /** 累计实付（分） */
    private Long totalPaidAmount;
    private Integer orderCount;
    private LocalDateTime joinedAt;
    private LocalDateTime lastOrderAt;
    @Version
    private Integer version;
}
