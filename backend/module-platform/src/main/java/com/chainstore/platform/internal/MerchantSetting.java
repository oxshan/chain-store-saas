package com.chainstore.platform.internal;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 商户配置（1:1，主键 = merchant_id；平台级表，按主键访问）。 */
@TableName("plat_merchant_setting")
public class MerchantSetting {

    @TableId(type = IdType.INPUT)
    private Long merchantId;
    private Integer unpaidCancelMinutes;
    private Integer autoConfirmDays;
    private Integer pointsEarnPerYuan;
    private Integer pointsPerYuan;
    private Integer pointsMaxDeductRatio;
    private Integer afterSaleDays;
    private Integer pickupOverdueDays;
    private Integer signedAutoConfirmDays;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
    @TableField(fill = FieldFill.INSERT)
    private Long createdBy;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updatedBy;


    public Long getMerchantId() {
        return merchantId;
    }

    public void setMerchantId(Long merchantId) {
        this.merchantId = merchantId;
    }

    public Integer getUnpaidCancelMinutes() {
        return unpaidCancelMinutes;
    }

    public void setUnpaidCancelMinutes(Integer unpaidCancelMinutes) {
        this.unpaidCancelMinutes = unpaidCancelMinutes;
    }

    public Integer getAutoConfirmDays() {
        return autoConfirmDays;
    }

    public void setAutoConfirmDays(Integer autoConfirmDays) {
        this.autoConfirmDays = autoConfirmDays;
    }

    public Integer getPointsEarnPerYuan() {
        return pointsEarnPerYuan;
    }

    public void setPointsEarnPerYuan(Integer pointsEarnPerYuan) {
        this.pointsEarnPerYuan = pointsEarnPerYuan;
    }

    public Integer getPointsPerYuan() {
        return pointsPerYuan;
    }

    public void setPointsPerYuan(Integer pointsPerYuan) {
        this.pointsPerYuan = pointsPerYuan;
    }

    public Integer getPointsMaxDeductRatio() {
        return pointsMaxDeductRatio;
    }

    public void setPointsMaxDeductRatio(Integer pointsMaxDeductRatio) {
        this.pointsMaxDeductRatio = pointsMaxDeductRatio;
    }

    public Integer getAfterSaleDays() {
        return afterSaleDays;
    }

    public void setAfterSaleDays(Integer afterSaleDays) {
        this.afterSaleDays = afterSaleDays;
    }

    public Integer getPickupOverdueDays() {
        return pickupOverdueDays;
    }

    public void setPickupOverdueDays(Integer pickupOverdueDays) {
        this.pickupOverdueDays = pickupOverdueDays;
    }

    public Integer getSignedAutoConfirmDays() {
        return signedAutoConfirmDays;
    }

    public void setSignedAutoConfirmDays(Integer signedAutoConfirmDays) {
        this.signedAutoConfirmDays = signedAutoConfirmDays;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
    }

    public Long getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(Long updatedBy) {
        this.updatedBy = updatedBy;
    }
}
