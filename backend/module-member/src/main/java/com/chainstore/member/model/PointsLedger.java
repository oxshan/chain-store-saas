package com.chainstore.member.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.member.api.PointsBizType;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 积分流水（mbr_points_ledger，商户业务表，只增不改不删）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mbr_points_ledger")
public class PointsLedger extends MerchantEntity {

    private Long memberId;
    /** 变动积分，增加为正、减少为负 */
    private Integer changePoints;
    /** 变动后余额，与会员余额一致 */
    private Integer balanceAfter;
    private PointsBizType bizType;
    /** 业务单号，同一业务类型下唯一（幂等） */
    private String bizNo;
    private String remark;
    /** 操作员工 ID；系统记账为 null */
    private Long operatorId;
}
