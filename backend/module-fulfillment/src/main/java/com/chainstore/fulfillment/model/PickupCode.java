package com.chainstore.fulfillment.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.chainstore.common.data.MerchantEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 自提核销码实体（{@code ful_pickup_code}）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ful_pickup_code")
public class PickupCode extends MerchantEntity {

    private Long shopOrderId;
    private Long locationId;
    private String code;
    private String status;
    private Long verifiedBy;
    private LocalDateTime verifiedAt;

    @Version
    private Integer version;
}
