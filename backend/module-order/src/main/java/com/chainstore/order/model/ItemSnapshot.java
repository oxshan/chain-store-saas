package com.chainstore.order.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@TableName("ord_item_snapshot")
public class ItemSnapshot extends MerchantEntity {

    private String md5;
    private String title;
    private String imageKey;
    private String specText;
    private String specJson;
    private String optionsJson;
    private Long originalPrice;
    private Long price;
    private Boolean sevenDayReturn;
    private Integer presaleLeadMinutes;
    private String detail;
}
