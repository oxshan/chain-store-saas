package com.chainstore.mall.convert;

import com.chainstore.mall.dto.HomeBannerDTO;
import com.chainstore.mall.dto.HomeCategoryEntryDTO;
import com.chainstore.mall.dto.HomeConfigRspDTO;
import com.chainstore.mall.dto.HomeProductGroupDTO;
import com.chainstore.mall.dto.MallCategoryRspDTO;
import com.chainstore.mall.dto.MallProductCardRspDTO;
import com.chainstore.mall.dto.MallProductDetailRspDTO;
import com.chainstore.mall.dto.MallSkuOptionRspDTO;
import com.chainstore.mall.dto.MallSkuRspDTO;
import com.chainstore.mall.dto.MallStoreBriefRspDTO;
import com.chainstore.mall.dto.MallStoreRspDTO;
import com.chainstore.mall.model.HomeConfig;
import com.chainstore.product.api.dto.CategoryNode;
import com.chainstore.product.api.dto.ProductCard;
import com.chainstore.product.api.dto.ProductDetail;
import com.chainstore.product.api.dto.ProductOption;
import com.chainstore.product.api.dto.SellableSku;
import com.chainstore.store.api.dto.LocationInfo;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** 商城模块 model / api DTO / Controller DTO 之间的转换。 */
public final class MallConvert {

    private static final TypeReference<List<HomeBannerDTO>> BANNER_LIST = new TypeReference<>() {
    };
    private static final TypeReference<List<HomeCategoryEntryDTO>> CATEGORY_ENTRY_LIST = new TypeReference<>() {
    };
    private static final TypeReference<List<HomeProductGroupDTO>> PRODUCT_GROUP_LIST = new TypeReference<>() {
    };

    private MallConvert() {
    }

    public static HomeConfigRspDTO toHomeConfigRsp(HomeConfig entity, JsonMapper json) {
        if (entity == null) {
            return HomeConfigRspDTO.builder()
                    .banners(new ArrayList<>())
                    .categoryEntries(new ArrayList<>())
                    .notice(null)
                    .productGroups(new ArrayList<>())
                    .publishedAt(null)
                    .build();
        }
        return HomeConfigRspDTO.builder()
                .banners(readList(json, entity.getBanners(), BANNER_LIST))
                .categoryEntries(readList(json, entity.getCategoryEntries(), CATEGORY_ENTRY_LIST))
                .notice(entity.getNotice())
                .productGroups(readList(json, entity.getProductGroups(), PRODUCT_GROUP_LIST))
                .publishedAt(entity.getPublishedAt())
                .build();
    }

    public static MallStoreBriefRspDTO toStoreBrief(LocationInfo location, Long distanceMeters) {
        if (location == null) {
            return null;
        }
        return MallStoreBriefRspDTO.builder()
                .id(location.getId())
                .name(location.getName())
                .code(location.getCode())
                .pickupEnabled(Boolean.TRUE.equals(location.getPickupEnabled()))
                .address(location.getAddress())
                .lat(location.getLat())
                .lng(location.getLng())
                .distanceMeters(distanceMeters)
                .build();
    }

    public static MallStoreRspDTO toStoreRsp(LocationInfo location, boolean expressEnabled, Long distanceMeters) {
        return MallStoreRspDTO.builder()
                .id(location.getId())
                .name(location.getName())
                .code(location.getCode())
                .pickupEnabled(Boolean.TRUE.equals(location.getPickupEnabled()))
                .expressEnabled(expressEnabled)
                .provinceCode(location.getProvinceCode())
                .cityCode(location.getCityCode())
                .districtCode(location.getDistrictCode())
                .address(location.getAddress())
                .lat(location.getLat())
                .lng(location.getLng())
                .phone(location.getPhone())
                .businessHours(location.getBusinessHours() != null ? location.getBusinessHours() : new ArrayList<>())
                .distanceMeters(distanceMeters)
                .amapUri(buildAmapUri(location))
                .build();
    }

    public static String buildAmapUri(LocationInfo location) {
        if (location.getLat() == null || location.getLng() == null) {
            return null;
        }
        String label = location.getName() != null ? location.getName() : "";
        String encodedName = URLEncoder.encode(label, StandardCharsets.UTF_8);
        return "https://uri.amap.com/marker?position="
                + location.getLng().stripTrailingZeros().toPlainString()
                + ","
                + location.getLat().stripTrailingZeros().toPlainString()
                + "&name=" + encodedName;
    }

    public static MallCategoryRspDTO toCategoryRsp(CategoryNode node) {
        List<MallCategoryRspDTO> children = node.getChildren() == null
                ? new ArrayList<>()
                : node.getChildren().stream().map(MallConvert::toCategoryRsp).toList();
        return MallCategoryRspDTO.builder()
                .id(node.getId())
                .name(node.getName())
                .sort(node.getSort())
                .children(children)
                .build();
    }

    public static MallProductCardRspDTO toProductCardRsp(
            ProductCard card,
            List<String> fulfillmentLabels,
            String presaleHint,
            Integer totalStock,
            boolean soldOut,
            Function<String, String> imageUrl) {
        return MallProductCardRspDTO.builder()
                .hqProductId(card.getHqProductId())
                .productId(card.getProductId())
                .categoryId(card.getCategoryId())
                .title(card.getTitle())
                .subtitle(card.getSubtitle())
                .mainImageKey(card.getMainImageKey())
                .mainImageUrl(imageUrl.apply(card.getMainImageKey()))
                .minPrice(card.getMinPrice())
                .minOriginalPrice(card.getMinOriginalPrice())
                .fulfillmentType(card.getFulfillmentType())
                .fulfillmentLabels(fulfillmentLabels)
                .presaleLeadMinutes(card.getPresaleLeadMinutes())
                .presaleHint(presaleHint)
                .totalStock(totalStock)
                .soldOut(soldOut)
                .build();
    }

    public static MallProductDetailRspDTO toProductDetailRsp(
            ProductDetail detail,
            List<String> fulfillmentLabels,
            String presaleHint,
            Map<Long, Integer> stockMap,
            Function<String, String> imageUrl) {
        ProductCard card = detail.getCard();
        List<MallSkuRspDTO> skus = new ArrayList<>();
        int sumStock = 0;
        boolean hasStockInfo = stockMap != null;
        boolean anyBuyableSku = false;
        if (detail.getSkus() != null) {
            for (SellableSku sku : detail.getSkus()) {
                boolean onSale = Boolean.TRUE.equals(sku.getOnSale());
                Integer available = hasStockInfo ? stockMap.getOrDefault(sku.getSkuId(), 0) : null;
                boolean skuSoldOut = !onSale || (available != null && available <= 0);
                if (onSale && available != null) {
                    sumStock += Math.max(0, available);
                }
                if (!skuSoldOut) {
                    anyBuyableSku = true;
                }
                skus.add(MallSkuRspDTO.builder()
                        .skuId(sku.getSkuId())
                        .hqSkuId(sku.getHqSkuId())
                        .specText(sku.getSpecText())
                        .imageKey(sku.getImageKey())
                        .price(sku.getPrice())
                        .originalPrice(sku.getOriginalPrice())
                        .onSale(onSale)
                        .availableStock(available)
                        .soldOut(skuSoldOut)
                        .options(toOptionList(sku.getOptions()))
                        .build());
            }
        }
        Integer totalStock = hasStockInfo ? sumStock : null;
        boolean soldOut = hasStockInfo && (!anyBuyableSku || sumStock <= 0);
        return MallProductDetailRspDTO.builder()
                .hqProductId(card.getHqProductId())
                .productId(card.getProductId())
                .categoryId(card.getCategoryId())
                .title(card.getTitle())
                .subtitle(card.getSubtitle())
                .mainImageKey(card.getMainImageKey())
                .mainImageUrl(imageUrl.apply(card.getMainImageKey()))
                .imageUrls(detail.getImageKeys().stream().map(imageUrl).filter(Objects::nonNull).toList())
                .imageKeys(detail.getImageKeys() != null ? detail.getImageKeys() : new ArrayList<>())
                .minPrice(card.getMinPrice())
                .minOriginalPrice(card.getMinOriginalPrice())
                .fulfillmentType(card.getFulfillmentType())
                .fulfillmentLabels(fulfillmentLabels)
                .presaleLeadMinutes(card.getPresaleLeadMinutes())
                .presaleHint(presaleHint)
                .detailHtml(detail.getDetailHtml())
                .sevenDayReturn(Boolean.TRUE.equals(detail.getSevenDayReturn()))
                .totalStock(totalStock)
                .soldOut(soldOut)
                .skus(skus)
                .build();
    }

    private static List<MallSkuOptionRspDTO> toOptionList(List<ProductOption> options) {
        if (options == null || options.isEmpty()) {
            return new ArrayList<>();
        }
        List<MallSkuOptionRspDTO> result = new ArrayList<>(options.size());
        for (ProductOption option : options) {
            result.add(MallSkuOptionRspDTO.builder()
                    .id(option.getOptionId())
                    .name(option.getName())
                    .type(option.getType())
                    .required(Boolean.TRUE.equals(option.getRequired()))
                    .choices(option.getChoices() != null ? option.getChoices() : new ArrayList<>())
                    .build());
        }
        return result;
    }

    private static <T> List<T> readList(JsonMapper json, String raw, TypeReference<List<T>> type) {
        if (raw == null || raw.isBlank()) {
            return new ArrayList<>();
        }
        List<T> parsed = json.readValue(raw, type);
        return parsed != null ? parsed : new ArrayList<>();
    }
}
