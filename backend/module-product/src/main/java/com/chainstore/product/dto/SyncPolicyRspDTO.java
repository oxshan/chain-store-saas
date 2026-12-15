package com.chainstore.product.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 商品同步策略。 */
@Data
public class SyncPolicyRspDTO {

    /** 门店可改字段 */
    private List<String> branchEditableFields = new ArrayList<>();
    /** 新建总部商品是否自动下发到全部分店 */
    private Boolean autoDistributeNew;
    /** 所有可选字段 */
    private List<SyncFieldRspDTO> availableFields = new ArrayList<>();
}
