package com.chainstore.order.bo;

import com.chainstore.order.enums.AfterSaleStatus;
import java.util.Set;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class AfterSaleFilterBO {
    private Long customerId;
    private Set<Long> locationIds;
    private Long storeId;
    private Long locationId;
    private Long id;
    private Long cursorId;
    private String orderNo;
    private String afterSaleNo;
    private AfterSaleStatus status;
}
