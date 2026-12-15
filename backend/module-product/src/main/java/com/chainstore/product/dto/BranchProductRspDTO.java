package com.chainstore.product.dto;

import com.chainstore.product.api.dto.FulfillmentType;
import com.chainstore.product.enums.ProductStatus;
import com.chainstore.product.enums.SyncStatus;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 门店商品详情（店长编辑页）：本店值、总部值、可改字段与已改字段。 */
@Data
public class BranchProductRspDTO {

    private Long id;
    private Long hqProductId;
    private Long locationId;
    private String categoryName;
    private FulfillmentType fulfillmentType;

    private String title;
    private String hqTitle;
    private String mainImageKey;
    private String mainImageUrl;
    private String hqMainImageUrl;
    private String detailHtml;
    private String hqDetailHtml;
    private Integer presaleLeadMinutes;
    private Integer hqPresaleLeadMinutes;

    /** 本店上下架 */
    private ProductStatus status;
    /** 总部上下架；总部下架时本店不能上架 */
    private ProductStatus hqStatus;

    private List<BranchProductSkuRspDTO> skus = new ArrayList<>();

    /** 总部开放给门店修改的字段 */
    private List<String> editableFields = new ArrayList<>();
    /** 本店改过的字段（策略字段名，去重） */
    private List<String> overriddenFields = new ArrayList<>();
    private SyncStatus syncStatus;
    /** 副本已同步到的总部内容版本 */
    private Integer syncedVersion;
    /** 总部当前内容版本 */
    private Integer hqVersion;
}
