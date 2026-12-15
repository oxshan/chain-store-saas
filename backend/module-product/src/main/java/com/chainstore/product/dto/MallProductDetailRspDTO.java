package com.chainstore.product.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** C 端商品详情（不含库存）。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class MallProductDetailRspDTO extends MallProductCardRspDTO {

    /** 轮播图地址；没有时为空列表 */
    private List<String> imageUrls = new ArrayList<>();
    /** 详情富文本：保存时已按白名单清洗 */
    private String detailHtml;
    private Boolean sevenDayReturn;
    /** 规格选择器；单规格商品为空列表 */
    private List<MallSpecGroupRspDTO> specs = new ArrayList<>();
    /** 全部 SKU（含停用的，用 onSale 区分） */
    private List<MallSkuRspDTO> skus = new ArrayList<>();
    private List<ProductOptionRspDTO> options = new ArrayList<>();
}
