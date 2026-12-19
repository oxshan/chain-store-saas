package com.chainstore.platform.dto;

import com.chainstore.platform.api.BusinessMode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** C 端店铺基本信息响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MallShopRspDTO {

    private String shopCode;
    private String name;
    private BusinessMode businessMode;
    private boolean expressEnabled;
    private boolean pickupEnabled;
    private boolean setupCompleted;
    private String logoUrl;
    private String contactPhone;
    private String contactAddress;
}
