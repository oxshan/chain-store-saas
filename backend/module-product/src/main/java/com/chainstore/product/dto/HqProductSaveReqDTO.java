package com.chainstore.product.dto;

import com.chainstore.product.api.dto.FulfillmentType;
import com.chainstore.product.enums.ProductStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/** 新建 / 修改总部商品（整体保存：SKU、加购项按列表整体替换）。 */
@Data
public class HqProductSaveReqDTO {

    @NotNull(message = "请选择商品分类")
    private Long categoryId;

    @NotBlank(message = "请填写商品标题")
    @Size(max = 128, message = "商品标题最多 128 个字")
    private String title;

    @Size(max = 255, message = "副标题最多 255 个字")
    private String subtitle;

    @Schema(description = "主图 key（由 /files/presign 签发）；不传 = 用轮播图第一张，都没有时为空")
    @Size(max = 255, message = "主图 key 过长")
    private String mainImageKey;

    @Schema(description = "轮播图 key，按顺序，最多 9 张")
    @Size(max = 9, message = "轮播图最多 9 张")
    private List<@NotBlank(message = "图片 key 不能为空") @Size(max = 255, message = "图片 key 过长") String> imageKeys;

    @Schema(description = "详情富文本；保存前按白名单清洗（去掉脚本、事件属性、javascript: 链接）")
    @Size(max = 200000, message = "商品详情过长")
    private String detailHtml;

    @NotNull(message = "请选择履约方式")
    private FulfillmentType fulfillmentType;

    @Schema(description = "提前预订时长（分钟），0 = 现货，最长 30 天")
    @NotNull(message = "请填写提前预订时长")
    @Min(value = 0, message = "提前预订时长不能小于 0")
    @Max(value = 43200, message = "提前预订时长最长 30 天")
    private Integer presaleLeadMinutes;

    @NotNull(message = "请选择是否支持七天无理由")
    private Boolean sevenDayReturn;

    @Schema(description = "运费模板；支持快递的商品必填，仅自提商品忽略")
    private Long freightTemplateId;

    @Schema(description = "仅新建时使用，默认 ON_SALE；修改时忽略（上下架用 PATCH /hq-products/status）")
    private ProductStatus status;

    @Schema(description = "排序值，小的在前；默认 0")
    @Min(value = 0, message = "排序值不能小于 0")
    @Max(value = 999999, message = "排序值不能大于 999999")
    private Integer sort;

    @Schema(description = "保存时强制覆盖所有门店改过的字段（生成 FORCE_OVERWRITE 同步任务）；默认 false，门店改过的字段不被覆盖")
    private Boolean forceOverwrite;

    @Schema(description = "SKU 列表。修改时不在列表里的已有 SKU 会被停用（不删除，订单和购物车还在引用）")
    @NotEmpty(message = "至少要有一个 SKU")
    @Size(max = 100, message = "SKU 最多 100 个")
    private List<@Valid @NotNull(message = "SKU 不能为空") HqProductSkuReqDTO> skus;

    @Schema(description = "加购项；修改时不在列表里的已有加购项会被删除")
    @Size(max = 10, message = "加购项最多 10 个")
    private List<@Valid @NotNull(message = "加购项不能为空") HqProductOptionReqDTO> options;
}
