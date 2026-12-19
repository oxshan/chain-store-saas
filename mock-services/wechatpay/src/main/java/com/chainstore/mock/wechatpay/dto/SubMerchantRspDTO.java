package com.chainstore.mock.wechatpay.dto;

import java.time.LocalDateTime;
import lombok.Data;

/** 子商户视图。 */
@Data
public class SubMerchantRspDTO {

    private String subMchid;
    private String name;
    private LocalDateTime createdAt;
}
