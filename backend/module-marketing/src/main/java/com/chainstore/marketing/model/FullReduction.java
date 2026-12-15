package com.chainstore.marketing.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 满减活动（mkt_full_reduction）。{@code tiers} 为 JSON 字符串。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mkt_full_reduction")
public class FullReduction extends MerchantEntity {

    private String name;
    private String tiers;
    private String storeScope;
    private String productScope;
    private LocalDateTime startAt;
    private LocalDateTime endAt;
    private String status;
}
