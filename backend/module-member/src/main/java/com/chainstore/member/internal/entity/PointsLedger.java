package com.chainstore.member.internal.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.member.api.PointsBizType;

/** 积分流水（商户业务表，只增不改不删）。 */
@TableName("mbr_points_ledger")
public class PointsLedger extends MerchantEntity {

    private Long memberId;
    private Integer changePoints;
    private Integer balanceAfter;
    private PointsBizType bizType;
    private String bizNo;
    private String remark;
    private Long operatorId;

    public Long getMemberId() {
        return memberId;
    }

    public void setMemberId(Long memberId) {
        this.memberId = memberId;
    }

    public Integer getChangePoints() {
        return changePoints;
    }

    public void setChangePoints(Integer changePoints) {
        this.changePoints = changePoints;
    }

    public Integer getBalanceAfter() {
        return balanceAfter;
    }

    public void setBalanceAfter(Integer balanceAfter) {
        this.balanceAfter = balanceAfter;
    }

    public PointsBizType getBizType() {
        return bizType;
    }

    public void setBizType(PointsBizType bizType) {
        this.bizType = bizType;
    }

    public String getBizNo() {
        return bizNo;
    }

    public void setBizNo(String bizNo) {
        this.bizNo = bizNo;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public Long getOperatorId() {
        return operatorId;
    }

    public void setOperatorId(Long operatorId) {
        this.operatorId = operatorId;
    }
}
