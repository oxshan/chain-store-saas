package com.chainstore.product.convert;

import com.chainstore.product.api.dto.OptionType;
import com.chainstore.product.dto.HqProductListRspDTO;
import com.chainstore.product.dto.HqProductOptionReqDTO;
import com.chainstore.product.dto.HqProductRspDTO;
import com.chainstore.product.dto.HqProductSaveReqDTO;
import com.chainstore.product.dto.HqProductSkuReqDTO;
import com.chainstore.product.dto.HqProductSkuRspDTO;
import com.chainstore.product.dto.ProductOptionRspDTO;
import com.chainstore.product.enums.SkuStatus;
import com.chainstore.product.model.Category;
import com.chainstore.product.model.Option;
import com.chainstore.product.model.Product;
import com.chainstore.product.model.Sku;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** 总部商品的转换。 */
public final class HqProductConvert {

    private HqProductConvert() {
    }

    /**
     * 把请求里的商品内容写到实体上（不含状态、归属、版本）。
     *
     * @param mainImageKey 已校验的主图 key
     * @param detailHtml   已清洗的详情
     */
    public static void applyContent(Product product, HqProductSaveReqDTO req, String mainImageKey, String detailHtml) {
        product.setCategoryId(req.getCategoryId());
        product.setTitle(req.getTitle().trim());
        product.setSubtitle(req.getSubtitle() == null ? "" : req.getSubtitle().trim());
        product.setMainImageKey(mainImageKey);
        product.setImageKeys(ProductJsonConvert.toJson(req.getImageKeys()));
        product.setDetailHtml(detailHtml);
        product.setFulfillmentType(req.getFulfillmentType());
        product.setPresaleLeadMinutes(req.getPresaleLeadMinutes());
        product.setSevenDayReturn(req.getSevenDayReturn());
        product.setFreightTemplateId(req.getFulfillmentType().supportsExpress() ? req.getFreightTemplateId() : null);
        product.setSort(req.getSort() == null ? 0 : req.getSort());
    }

    /** 把请求里的 SKU 内容写到实体上（不含归属）。规格需已规范化。 */
    public static void applySku(Sku sku, HqProductSkuReqDTO req, LinkedHashMap<String, String> spec) {
        sku.setSpecJson(ProductJsonConvert.toJson(spec));
        sku.setSpecText(SpecConvert.text(spec));
        sku.setSkuCode(req.getSkuCode() == null ? "" : req.getSkuCode().trim());
        sku.setOriginalPrice(req.getOriginalPrice() == null ? 0L : req.getOriginalPrice());
        sku.setPrice(req.getPrice());
        sku.setWeightGrams(req.getWeightGrams() == null ? 0 : req.getWeightGrams());
        sku.setStatus(req.getStatus() == null ? SkuStatus.ACTIVE : req.getStatus());
    }

    public static void applyOption(Option option, HqProductOptionReqDTO req) {
        option.setName(req.getName().trim());
        option.setType(req.getType());
        option.setRequired(req.getRequired());
        option.setChoices(ProductJsonConvert.toJson(req.getType() == OptionType.SELECT
                ? req.getChoices().stream().map(String::trim).distinct().toList()
                : List.of()));
    }

    public static HqProductSkuRspDTO toSkuRsp(Sku sku) {
        HqProductSkuRspDTO dto = new HqProductSkuRspDTO();
        dto.setId(sku.getId());
        dto.setSpec(SpecConvert.ordered(sku));
        dto.setSpecText(sku.getSpecText());
        dto.setSkuCode(sku.getSkuCode());
        dto.setOriginalPrice(sku.getOriginalPrice());
        dto.setPrice(sku.getPrice());
        dto.setWeightGrams(sku.getWeightGrams());
        dto.setStatus(sku.getStatus());
        return dto;
    }

    public static ProductOptionRspDTO toOptionRsp(Option option) {
        ProductOptionRspDTO dto = new ProductOptionRspDTO();
        dto.setId(option.getId());
        dto.setName(option.getName());
        dto.setType(option.getType());
        dto.setRequired(option.getRequired());
        dto.setChoices(ProductJsonConvert.toStringList(option.getChoices()));
        return dto;
    }

    public static HqProductRspDTO toRsp(Product p, List<Sku> skus, List<Option> options, Function<String, String> urlOf) {
        HqProductRspDTO dto = new HqProductRspDTO();
        dto.setId(p.getId());
        dto.setCategoryId(p.getCategoryId());
        dto.setTitle(p.getTitle());
        dto.setSubtitle(p.getSubtitle());
        dto.setMainImageKey(p.getMainImageKey());
        dto.setMainImageUrl(urlOf.apply(p.getMainImageKey()));
        List<String> keys = ProductJsonConvert.toStringList(p.getImageKeys());
        dto.setImageKeys(keys);
        dto.setImageUrls(keys.stream().map(urlOf).toList());
        dto.setDetailHtml(p.getDetailHtml());
        dto.setFulfillmentType(p.getFulfillmentType());
        dto.setPresaleLeadMinutes(p.getPresaleLeadMinutes());
        dto.setSevenDayReturn(p.getSevenDayReturn());
        dto.setFreightTemplateId(p.getFreightTemplateId());
        dto.setStatus(p.getStatus());
        dto.setSort(p.getSort());
        dto.setContentVersion(p.getContentVersion());
        dto.setSkus(skus.stream().map(HqProductConvert::toSkuRsp).toList());
        dto.setOptions(options.stream().map(HqProductConvert::toOptionRsp).toList());
        dto.setCreatedAt(p.getCreatedAt());
        dto.setUpdatedAt(p.getUpdatedAt());
        return dto;
    }

    public static HqProductListRspDTO toListRsp(Product p, List<Sku> skus, Map<Long, Category> categories,
            Function<String, String> urlOf) {
        HqProductListRspDTO dto = new HqProductListRspDTO();
        dto.setId(p.getId());
        dto.setTitle(p.getTitle());
        dto.setMainImageUrl(urlOf.apply(p.getMainImageKey()));
        dto.setCategoryId(p.getCategoryId());
        dto.setCategoryName(CategoryConvert.displayName(p.getCategoryId(), categories));
        List<Long> prices = skus.stream().filter(s -> s.getStatus() == SkuStatus.ACTIVE).map(Sku::getPrice).toList();
        dto.setMinPrice(prices.stream().min(Long::compare).orElse(0L));
        dto.setMaxPrice(prices.stream().max(Long::compare).orElse(0L));
        dto.setActiveSkuCount(prices.size());
        dto.setSpecSummary(SpecConvert.summary(skus));
        dto.setFulfillmentType(p.getFulfillmentType());
        dto.setPresaleLeadMinutes(p.getPresaleLeadMinutes());
        dto.setStatus(p.getStatus());
        dto.setSort(p.getSort());
        dto.setUpdatedAt(p.getUpdatedAt());
        return dto;
    }
}
