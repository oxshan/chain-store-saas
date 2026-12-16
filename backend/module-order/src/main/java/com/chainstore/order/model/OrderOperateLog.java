package com.chainstore.order.model;

import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.MerchantEntity;
import com.chainstore.order.enums.OrderLevel;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

@Data
@EqualsAndHashCode(callSuper = true)
@ToString(onlyExplicitlyIncluded = true)
@TableName("ord_order_operate_log")
public class OrderOperateLog extends MerchantEntity {

    private Long orderId;
    private OrderLevel level;
    private String operateType;
    private String operatorType;
    private Long operatorId;
    private String fromContent;
    private String toContent;
    private String remark;
}
