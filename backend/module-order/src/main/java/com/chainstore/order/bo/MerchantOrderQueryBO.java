package com.chainstore.order.bo;

import com.chainstore.order.api.dto.OrderStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户后台店铺级订单分页查询条件（经权限与手机号反查解析后的内部查询对象）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MerchantOrderQueryBO {

    private OrderStatus status;
    private String fulfillmentType;
    private Long requestedLocationId;
    private List<Long> scopeLocationIds;
    private String orderNoPrefix;
    private List<Long> customerIds;
    private LocalDateTime createdFrom;
    private LocalDateTime createdTo;
    private Boolean pickupOverdue;
    private LocalDate nowDate;
    private LocalTime nowTime;
}
