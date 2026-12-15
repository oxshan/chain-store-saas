package com.chainstore.product.dto;

import com.chainstore.product.api.dto.FulfillmentType;
import com.chainstore.product.enums.ProductStatus;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 总部商品详情（后台编辑）。 */
@Data
public class HqProductRspDTO {

    private Long id;
    private Long categoryId;
    private String title;
    private String subtitle;
    /** 主图 key，可为空串 */
    private String mainImageKey;
    /** 主图地址；没有主图或对象存储未启用时为 null */
    private String mainImageUrl;
    private List<String> imageKeys = new ArrayList<>();
    /** 与 imageKeys 一一对应；对象存储未启用时元素为 null */
    private List<String> imageUrls = new ArrayList<>();
    /** 已清洗过的详情富文本 */
    private String detailHtml;
    private FulfillmentType fulfillmentType;
    private Integer presaleLeadMinutes;
    private Boolean sevenDayReturn;
    /** 仅自提商品为 null */
    private Long freightTemplateId;
    private ProductStatus status;
    private Integer sort;
    /** 内容版本，每次保存 +1 */
    private Integer contentVersion;
    /** 全部 SKU（含停用的），按设置顺序 */
    private List<HqProductSkuRspDTO> skus = new ArrayList<>();
    private List<ProductOptionRspDTO> options = new ArrayList<>();
    /** 本次保存触发的同步任务（独立库存模式下有副本时）；没有时为 null */
    private Long syncTaskId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
