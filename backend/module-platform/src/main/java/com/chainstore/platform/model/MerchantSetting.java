package com.chainstore.platform.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 商户配置（1:1，主键 = merchant_id；平台级表，按主键访问）。 */
@Data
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
}
