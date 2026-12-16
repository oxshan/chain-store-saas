package com.chainstore.product.convert;

import com.chainstore.common.error.BizException;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.product.api.dto.ProductCard;
import com.chainstore.product.api.dto.ProductDetail;
import com.chainstore.product.api.dto.ProductOption;
import com.chainstore.product.api.dto.SellableSku;
import com.chainstore.product.bo.SellableProductBO;
import com.chainstore.product.bo.SellableSkuBO;
import com.chainstore.product.dto.MallProductCardRspDTO;
import com.chainstore.product.dto.MallProductDetailRspDTO;
import com.chainstore.product.dto.MallSkuRspDTO;
import com.chainstore.product.enums.OwnerType;
import com.chainstore.product.model.Option;
import com.chainstore.product.model.Product;
import com.chainstore.product.model.Sku;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/** 门店实际售卖商品（{@link SellableProductBO}）到跨模块 DTO 和 C 端出参的转换。 */
public final class SellableProductConvert {

    private SellableProductConvert() {
    }

    public static ProductCard toCard(SellableProductBO bo) {
        Product p = bo.getProduct();
        Sku cheapest = bo.cheapestActiveSku();
        return ProductCard.builder()
                .hqProductId(p.hqProductId())
                .productId(p.getId())
                .onSaleSkuIds(bo.getSkus().stream().filter(bo::skuOnSale).map(Sku::getId).toList())
                .categoryId(p.getCategoryId())
                .title(p.getTitle())
                .subtitle(p.getSubtitle())
                .mainImageKey(p.getMainImageKey())
                .minPrice(cheapest == null ? 0L : cheapest.getPrice())
                .minOriginalPrice(cheapest == null ? 0L : cheapest.getOriginalPrice())
                .fulfillmentType(p.getFulfillmentType())
                .presaleLeadMinutes(p.getPresaleLeadMinutes())
                .build();
    }

    public static ProductOption toOption(Option o) {
        return ProductOption.builder()
                .optionId(o.getId())
                .name(o.getName())
                .type(o.getType())
                .required(o.getRequired())
                .choices(ProductJsonConvert.toStringList(o.getChoices()))
                .build();
    }

    public static SellableSku toSellableSku(SellableSkuBO bo) {
        return toSellableSku(bo.getProduct(), bo.getSku());
    }

    public static SellableSku toSellableSku(SellableProductBO bo, Sku sku) {
        Product p = bo.getProduct();
        if (p.getId() == null || !p.getId().equals(sku.getProductId()) || sku.getId() == null
                || p.getOwnerType() == null || p.getOwnerType() != sku.getOwnerType()
                || !Objects.equals(p.getLocationId(), sku.getLocationId())
                || !Objects.equals(p.getMerchantId(), sku.getMerchantId())) {
            throw new BizException(ProductErrorCode.PRODUCT_UNAVAILABLE);
        }
        if (p.getOwnerType() == OwnerType.BRANCH && (sku.getSourceSkuId() == null || sku.getSourceSkuId() <= 0
                || bo.getHq() == null || bo.getHq().getOwnerType() != OwnerType.HQ
                || p.getSourceProductId() == null || !p.getSourceProductId().equals(bo.getHq().getId()))) {
            throw new BizException(ProductErrorCode.PRODUCT_UNAVAILABLE);
        }
        return SellableSku.builder()
                .productId(p.getId())
                .skuId(sku.getId())
                .hqProductId(p.hqProductId())
                .hqSkuId(sku.hqSkuId())
                .categoryId(p.getCategoryId())
                .title(p.getTitle())
                .specText(sku.getSpecText())
                .spec(SpecConvert.sellableSpec(sku))
                .imageKey(p.getMainImageKey())
                .price(sku.getPrice())
                .originalPrice(sku.getOriginalPrice())
                .fulfillmentType(p.getFulfillmentType())
                .presaleLeadMinutes(p.getPresaleLeadMinutes())
                .sevenDayReturn(p.getSevenDayReturn())
                .freightTemplateId(p.getFreightTemplateId())
                .weightGrams(sku.getWeightGrams())
                .onSale(bo.skuOnSale(sku))
                .options(bo.getOptions().stream().map(SellableProductConvert::toOption).toList())
                .build();
    }

    public static ProductDetail toDetail(SellableProductBO bo) {
        Product p = bo.getProduct();
        List<SellableSku> skus = bo.getSkus().stream().map(sku -> toSellableSku(bo, sku)).toList();
        if (skus.stream().map(SellableSku::getHqSkuId).distinct().count() != skus.size()) {
            throw new BizException(ProductErrorCode.PRODUCT_UNAVAILABLE);
        }
        return ProductDetail.builder()
                .card(toCard(bo))
                .imageKeys(ProductJsonConvert.toStringList(p.getImageKeys()))
                .detailHtml(p.getDetailHtml())
                .sevenDayReturn(p.getSevenDayReturn())
                .skus(skus)
                .build();
    }

    public static MallProductCardRspDTO toMallCard(SellableProductBO bo, Function<String, String> urlOf) {
        MallProductCardRspDTO dto = new MallProductCardRspDTO();
        fillCard(dto, toCard(bo), urlOf);
        return dto;
    }

    private static void fillCard(MallProductCardRspDTO dto, ProductCard card, Function<String, String> urlOf) {
        dto.setHqProductId(card.getHqProductId());
        dto.setProductId(card.getProductId());
        dto.setCategoryId(card.getCategoryId());
        dto.setTitle(card.getTitle());
        dto.setSubtitle(card.getSubtitle());
        dto.setMainImageUrl(urlOf.apply(card.getMainImageKey()));
        dto.setMinPrice(card.getMinPrice());
        dto.setMinOriginalPrice(card.getMinOriginalPrice());
        dto.setFulfillmentType(card.getFulfillmentType());
        dto.setPresaleLeadMinutes(card.getPresaleLeadMinutes());
    }

    public static MallProductDetailRspDTO toMallDetail(SellableProductBO bo, Function<String, String> urlOf) {
        MallProductDetailRspDTO dto = new MallProductDetailRspDTO();
        fillCard(dto, toCard(bo), urlOf);
        Product p = bo.getProduct();
        dto.setImageUrls(ProductJsonConvert.toStringList(p.getImageKeys()).stream().map(urlOf).toList());
        dto.setDetailHtml(p.getDetailHtml());
        dto.setSevenDayReturn(p.getSevenDayReturn());
        dto.setSpecs(SpecConvert.groups(bo.getSkus()));
        List<MallSkuRspDTO> skus = bo.getSkus().stream().map(s -> {
            MallSkuRspDTO sku = new MallSkuRspDTO();
            sku.setHqSkuId(s.hqSkuId());
            sku.setSkuId(s.getId());
            sku.setSpec(SpecConvert.ordered(s));
            sku.setSpecText(s.getSpecText());
            sku.setPrice(s.getPrice());
            sku.setOriginalPrice(s.getOriginalPrice());
            sku.setOnSale(bo.skuOnSale(s));
            return sku;
        }).toList();
        dto.setSkus(skus);
        dto.setOptions(bo.getOptions().stream().map(HqProductConvert::toOptionRsp).toList());
        return dto;
    }
}
