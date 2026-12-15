package com.chainstore.mall.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.geo.GeoClient;
import com.chainstore.common.geo.dto.GeoPoint;
import com.chainstore.common.geo.dto.IpLocation;
import com.chainstore.common.geo.dto.ReverseGeocodeResult;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.inventory.api.StockApi;
import com.chainstore.mall.convert.MallConvert;
import com.chainstore.mall.dto.HomeConfigRspDTO;
import com.chainstore.mall.dto.HomeProductGroupDTO;
import com.chainstore.mall.dto.MallCategoryRspDTO;
import com.chainstore.mall.dto.MallHomeProductGroupRspDTO;
import com.chainstore.mall.dto.MallHomeRspDTO;
import com.chainstore.mall.dto.MallLocationHintRspDTO;
import com.chainstore.mall.dto.MallProductCardRspDTO;
import com.chainstore.mall.dto.MallProductDetailRspDTO;
import com.chainstore.mall.dto.MallShopSummaryRspDTO;
import com.chainstore.mall.dto.MallStoreBriefRspDTO;
import com.chainstore.mall.dto.MallStoreRspDTO;
import com.chainstore.mall.mapper.HomeConfigMapper;
import com.chainstore.mall.service.MallBrowseService;
import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.CurrentMerchant;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantInfoApi;
import com.chainstore.platform.api.MerchantSettingApi;
import com.chainstore.platform.api.MerchantSettings;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.api.ShopDirectory;
import com.chainstore.platform.api.ShopRef;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.product.api.ProductQueryApi;
import com.chainstore.product.api.dto.CategoryNode;
import com.chainstore.product.api.dto.ProductCard;
import com.chainstore.product.api.dto.ProductDetail;
import com.chainstore.product.api.dto.SellableSku;
import com.chainstore.store.api.StoreErrorCode;
import com.chainstore.store.api.StoreLocationApi;
import com.chainstore.store.api.dto.LocationInfo;
import com.chainstore.store.api.dto.LocationStatus;
import com.chainstore.store.api.dto.LocationType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** C 端店铺入口与浏览聚合服务实现。 */
@Service
public class MallBrowseServiceImpl implements MallBrowseService {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;

    private final ShopDirectory shopDirectory;
    private final MerchantInfoApi merchantInfoApi;
    private final MerchantSettingApi merchantSettingApi;
    private final HomeConfigMapper homeConfigMapper;
    private final JsonMapper json;
    private final ObjectProvider<StoreLocationApi> storeLocationApiProvider;
    private final ObjectProvider<ProductQueryApi> productQueryApiProvider;
    private final ObjectProvider<StockApi> stockApiProvider;
    private final ObjectProvider<GeoClient> geoClientProvider;

    public MallBrowseServiceImpl(
            ShopDirectory shopDirectory,
            MerchantInfoApi merchantInfoApi,
            MerchantSettingApi merchantSettingApi,
            HomeConfigMapper homeConfigMapper,
            JsonMapper json,
            ObjectProvider<StoreLocationApi> storeLocationApiProvider,
            ObjectProvider<ProductQueryApi> productQueryApiProvider,
            ObjectProvider<StockApi> stockApiProvider,
            ObjectProvider<GeoClient> geoClientProvider) {
        this.shopDirectory = shopDirectory;
        this.merchantInfoApi = merchantInfoApi;
        this.merchantSettingApi = merchantSettingApi;
        this.homeConfigMapper = homeConfigMapper;
        this.json = json;
        this.storeLocationApiProvider = storeLocationApiProvider;
        this.productQueryApiProvider = productQueryApiProvider;
        this.stockApiProvider = stockApiProvider;
        this.geoClientProvider = geoClientProvider;
    }

    @Override
    public MallShopSummaryRspDTO shopSummary(String shopCode) {
        ShopRef shop = requireOpenShop(shopCode);
        return MerchantContext.callAs(shop.merchantId(), () -> {
            HomeConfigRspDTO config = MallConvert.toHomeConfigRsp(homeConfigMapper.selectCurrent(), json);
            return buildShopSummary(config.getNotice());
        });
    }

    @Override
    public List<MallStoreRspDTO> listStores(
            String shopCode, BigDecimal lat, BigDecimal lng, String city, String keyword) {
        ShopRef shop = requireOpenShop(shopCode);
        return MerchantContext.callAs(shop.merchantId(), () -> {
            StoreLocationApi storeApi = storeLocationApiProvider.getIfAvailable();
            if (storeApi == null) {
                return new ArrayList<>();
            }
            MerchantSettings settings = merchantSettingApi.current();
            List<LocationInfo> activeStores = listActiveStores(storeApi);
            return StoreDistanceSorter.filterAndSort(activeStores, settings.expressEnabled(), lat, lng, city, keyword);
        });
    }

    @Override
    public MallLocationHintRspDTO reverseLocation(String shopCode, BigDecimal lat, BigDecimal lng) {
        requireOpenShop(shopCode);
        GeoClient geoClient = geoClientProvider.getIfAvailable();
        if (geoClient == null || !geoClient.enabled() || lat == null || lng == null) {
            return MallLocationHintRspDTO.builder().enabled(false).build();
        }
        try {
            Optional<ReverseGeocodeResult> result = geoClient.reverseGeocode(new GeoPoint(lng, lat), false);
            if (result.isEmpty()) {
                return MallLocationHintRspDTO.builder().enabled(true).lat(lat).lng(lng).build();
            }
            ReverseGeocodeResult r = result.get();
            return MallLocationHintRspDTO.builder()
                    .enabled(true)
                    .province(r.getProvinceName())
                    .city(r.getCityName())
                    .district(r.getDistrictName())
                    .address(r.getFormattedAddress())
                    .lat(lat)
                    .lng(lng)
                    .build();
        } catch (BizException e) {
            return MallLocationHintRspDTO.builder().enabled(false).build();
        }
    }

    @Override
    public MallLocationHintRspDTO locateByIp(String shopCode, String clientIp) {
        requireOpenShop(shopCode);
        GeoClient geoClient = geoClientProvider.getIfAvailable();
        if (geoClient == null || !geoClient.enabled()) {
            return MallLocationHintRspDTO.builder().enabled(false).build();
        }
        try {
            Optional<IpLocation> result = geoClient.locateIp(clientIp);
            if (result.isEmpty()) {
                return MallLocationHintRspDTO.builder().enabled(true).build();
            }
            IpLocation loc = result.get();
            BigDecimal centerLat = null;
            BigDecimal centerLng = null;
            if (loc.getSouthWest() != null && loc.getNorthEast() != null) {
                centerLat = loc.getSouthWest().getLat().add(loc.getNorthEast().getLat())
                        .divide(BigDecimal.valueOf(2));
                centerLng = loc.getSouthWest().getLng().add(loc.getNorthEast().getLng())
                        .divide(BigDecimal.valueOf(2));
            }
            return MallLocationHintRspDTO.builder()
                    .enabled(true)
                    .province(loc.getProvinceName())
                    .city(loc.getCityName())
                    .lat(centerLat)
                    .lng(centerLng)
                    .build();
        } catch (BizException e) {
            return MallLocationHintRspDTO.builder().enabled(false).build();
        }
    }

    @Override
    public MallHomeRspDTO home(String shopCode, Long storeId) {
        ShopRef shop = requireOpenShop(shopCode);
        return MerchantContext.callAs(shop.merchantId(), () -> {
            HomeConfigRspDTO config = MallConvert.toHomeConfigRsp(homeConfigMapper.selectCurrent(), json);
            MallShopSummaryRspDTO summary = buildShopSummary(config.getNotice());
            MerchantSettings settings = merchantSettingApi.current();
            LocationInfo currentStore = resolveStore(storeId);
            Long stockLocationId = resolveStockLocationId(currentStore, settings);

            List<MallHomeProductGroupRspDTO> groups = resolveHomeGroups(
                    config.getProductGroups(), currentStore, stockLocationId, settings);

            return MallHomeRspDTO.builder()
                    .shop(summary)
                    .currentStore(MallConvert.toStoreBrief(currentStore, null))
                    .banners(config.getBanners())
                    .notice(config.getNotice())
                    .categoryEntries(config.getCategoryEntries())
                    .productGroups(groups)
                    .publishedAt(config.getPublishedAt())
                    .build();
        });
    }

    @Override
    public List<MallCategoryRspDTO> categories(String shopCode) {
        ShopRef shop = requireOpenShop(shopCode);
        return MerchantContext.callAs(shop.merchantId(), () -> {
            ProductQueryApi productApi = productQueryApiProvider.getIfAvailable();
            if (productApi == null) {
                return new ArrayList<>();
            }
            List<CategoryNode> tree = productApi.categories();
            return tree == null ? new ArrayList<>() : tree.stream().map(MallConvert::toCategoryRsp).toList();
        });
    }

    @Override
    public CursorPageResult<MallProductCardRspDTO> listProducts(
            String shopCode, Long storeId, Long categoryId, String cursor, int pageSize) {
        ShopRef shop = requireOpenShop(shopCode);
        int size = pageSize <= 0 ? DEFAULT_PAGE_SIZE : Math.min(pageSize, MAX_PAGE_SIZE);
        return MerchantContext.callAs(shop.merchantId(), () -> {
            ProductQueryApi productApi = productQueryApiProvider.getIfAvailable();
            if (productApi == null) {
                return new CursorPageResult<>(new ArrayList<>(), null, false);
            }
            MerchantSettings settings = merchantSettingApi.current();
            LocationInfo currentStore = resolveStore(storeId);
            if (currentStore == null && settings.inventoryMode() != InventoryMode.SHARED) {
                return new CursorPageResult<>(new ArrayList<>(), null, false);
            }
            long effectiveStoreId = currentStore != null ? currentStore.getId() : 0L;
            Long stockLocationId = resolveStockLocationId(currentStore, settings);

            CursorPageResult<ProductCard> page = productApi.listOnSale(effectiveStoreId, categoryId, cursor, size);
            List<MallProductCardRspDTO> items = enrichProductCards(
                    page.list(), effectiveStoreId, stockLocationId, settings);
            return new CursorPageResult<>(items, page.nextCursor(), page.hasMore());
        });
    }

    @Override
    public MallProductDetailRspDTO productDetail(String shopCode, Long storeId, long hqProductId) {
        ShopRef shop = requireOpenShop(shopCode);
        return MerchantContext.callAs(shop.merchantId(), () -> {
            ProductQueryApi productApi = productQueryApiProvider.getIfAvailable();
            if (productApi == null) {
                throw new BizException(ProductErrorCode.PRODUCT_NOT_FOUND);
            }
            MerchantSettings settings = merchantSettingApi.current();
            LocationInfo currentStore = resolveStore(storeId);
            if (currentStore == null && settings.inventoryMode() != InventoryMode.SHARED) {
                throw new BizException(ProductErrorCode.PRODUCT_NOT_FOUND);
            }
            long effectiveStoreId = currentStore != null ? currentStore.getId() : 0L;
            Long stockLocationId = resolveStockLocationId(currentStore, settings);

            ProductDetail detail = productApi.detail(effectiveStoreId, hqProductId)
                    .orElseThrow(() -> new BizException(ProductErrorCode.PRODUCT_NOT_FOUND));

            Map<Long, Integer> stockMap = null;
            StockApi stockApi = stockApiProvider.getIfAvailable();
            if (stockApi != null && stockLocationId != null && detail.getSkus() != null && !detail.getSkus().isEmpty()) {
                List<Long> skuIds = detail.getSkus().stream().map(SellableSku::getSkuId).toList();
                stockMap = stockApi.available(stockLocationId, skuIds);
            }

            ProductCard card = detail.getCard();
            List<String> labels = FulfillmentHintFormatter.fulfillmentLabels(
                    card.getFulfillmentType(), settings.expressEnabled(), settings.pickupEnabled());
            String presaleHint = FulfillmentHintFormatter.presaleHint(
                    card.getFulfillmentType(), card.getPresaleLeadMinutes());
            return MallConvert.toProductDetailRsp(detail, labels, presaleHint, stockMap);
        });
    }

    private ShopRef requireOpenShop(String shopCode) {
        ShopRef shop = shopDirectory.findByShopCode(shopCode)
                .orElseThrow(() -> new BizException(PlatformErrorCode.SHOP_NOT_FOUND));
        if (!shop.active()) {
            throw new BizException(PlatformErrorCode.MERCHANT_SUSPENDED);
        }
        return shop;
    }

    private MallShopSummaryRspDTO buildShopSummary(String notice) {
        CurrentMerchant merchant = merchantInfoApi.current();
        MerchantSettings settings = merchantSettingApi.current();
        StoreLocationApi storeApi = storeLocationApiProvider.getIfAvailable();
        List<LocationInfo> activeStores = storeApi != null ? listActiveStores(storeApi) : List.of();
        LocationInfo defaultStore = activeStores.isEmpty() ? null : activeStores.getFirst();

        boolean expressOnly = settings.expressEnabled() && !settings.pickupEnabled();
        boolean pickupOnly = settings.pickupEnabled() && !settings.expressEnabled();
        boolean hideStoreSelector = expressOnly
                && (merchant.businessMode() == BusinessMode.SINGLE || settings.inventoryMode() == InventoryMode.SHARED);
        boolean requireStoreSelection = !hideStoreSelector && activeStores.size() > 1
                && (pickupOnly || (merchant.businessMode() == BusinessMode.CHAIN
                && settings.inventoryMode() == InventoryMode.PER_STORE));

        return MallShopSummaryRspDTO.builder()
                .shopCode(merchant.shopCode())
                .name(merchant.name())
                .businessMode(merchant.businessMode())
                .inventoryMode(settings.inventoryMode())
                .expressEnabled(settings.expressEnabled())
                .pickupEnabled(settings.pickupEnabled())
                .notice(notice)
                .requireStoreSelection(requireStoreSelection)
                .hideStoreSelector(hideStoreSelector)
                .defaultStore(MallConvert.toStoreBrief(defaultStore, null))
                .build();
    }

    private LocationInfo resolveStore(Long storeId) {
        StoreLocationApi storeApi = storeLocationApiProvider.getIfAvailable();
        if (storeApi == null) {
            return null;
        }
        if (storeId != null) {
            LocationInfo store = getLocation(storeApi, storeId);
            if (store.getType() != LocationType.STORE) {
                throw new BizException(StoreErrorCode.LOCATION_NOT_FOUND);
            }
            if (store.getStatus() != LocationStatus.ACTIVE) {
                throw new BizException(StoreErrorCode.LOCATION_DISABLED);
            }
            return store;
        }
        List<LocationInfo> activeStores = listActiveStores(storeApi);
        return activeStores.isEmpty() ? null : activeStores.getFirst();
    }

    private Long resolveStockLocationId(LocationInfo selectedStore, MerchantSettings settings) {
        StoreLocationApi storeApi = storeLocationApiProvider.getIfAvailable();
        if (storeApi == null) {
            return null;
        }
        if (selectedStore != null) {
            try {
                LocationInfo stockLoc = storeApi.stockLocation(selectedStore.getId());
                return stockLoc != null ? stockLoc.getId() : null;
            } catch (BizException e) {
                // 共享库存模式尚未配置总部仓等场景，允许继续浏览商品（不阻断页面）
                if (e.errorCode() == StoreErrorCode.HQ_WAREHOUSE_MISSING) {
                    return null;
                }
                throw e;
            } catch (UnsupportedOperationException e) {
                // 兼容 F3 合并前的 StoreLocationApi 占位实现
                if (settings.inventoryMode() == InventoryMode.SHARED) {
                    return findActiveHqWarehouseId(storeApi);
                }
                return selectedStore.getId();
            }
        }
        if (settings.inventoryMode() == InventoryMode.SHARED) {
            try {
                return storeApi.hqWarehouse()
                        .filter(loc -> loc.getStatus() == LocationStatus.ACTIVE)
                        .map(LocationInfo::getId)
                        .orElse(null);
            } catch (UnsupportedOperationException e) {
                return findActiveHqWarehouseId(storeApi);
            }
        }
        return null;
    }

    private static List<LocationInfo> listActiveStores(StoreLocationApi storeApi) {
        try {
            return storeApi.listActive(LocationType.STORE);
        } catch (UnsupportedOperationException e) {
            return storeApi.listAll().stream()
                    .filter(loc -> loc.getType() == LocationType.STORE && loc.getStatus() == LocationStatus.ACTIVE)
                    .toList();
        }
    }

    private static LocationInfo getLocation(StoreLocationApi storeApi, long locationId) {
        try {
            return storeApi.get(locationId);
        } catch (UnsupportedOperationException e) {
            List<LocationInfo> found = storeApi.findByIds(List.of(locationId));
            if (found.isEmpty()) {
                throw new BizException(StoreErrorCode.LOCATION_NOT_FOUND);
            }
            return found.getFirst();
        }
    }

    private static Long findActiveHqWarehouseId(StoreLocationApi storeApi) {
        return storeApi.listAll().stream()
                .filter(loc -> Boolean.TRUE.equals(loc.getHqWarehouse()) && loc.getStatus() == LocationStatus.ACTIVE)
                .map(LocationInfo::getId)
                .findFirst()
                .orElse(null);
    }

    private List<MallHomeProductGroupRspDTO> resolveHomeGroups(
            List<HomeProductGroupDTO> rawGroups,
            LocationInfo currentStore,
            Long stockLocationId,
            MerchantSettings settings) {
        if (rawGroups == null || rawGroups.isEmpty()) {
            return new ArrayList<>();
        }
        ProductQueryApi productApi = productQueryApiProvider.getIfAvailable();
        if (productApi == null || (currentStore == null && settings.inventoryMode() != InventoryMode.SHARED)) {
            return rawGroups.stream()
                    .map(g -> MallHomeProductGroupRspDTO.builder().title(g.getTitle()).products(new ArrayList<>()).build())
                    .toList();
        }
        long effectiveStoreId = currentStore != null ? currentStore.getId() : 0L;

        // 一次汇总所有分组里的总部商品 ID，批量查询商品卡片与库存
        Set<Long> allIds = new LinkedHashSet<>();
        for (HomeProductGroupDTO group : rawGroups) {
            if (group.getHqProductIds() != null) {
                for (String idStr : group.getHqProductIds()) {
                    parseLongSafe(idStr).ifPresent(allIds::add);
                }
            }
        }
        if (allIds.isEmpty()) {
            return rawGroups.stream()
                    .map(g -> MallHomeProductGroupRspDTO.builder().title(g.getTitle()).products(new ArrayList<>()).build())
                    .toList();
        }

        List<ProductCard> fetched = productApi.listByHqProductIds(effectiveStoreId, new ArrayList<>(allIds));
        List<MallProductCardRspDTO> enriched = enrichProductCards(fetched, effectiveStoreId, stockLocationId, settings);
        Map<Long, MallProductCardRspDTO> byHqId = new LinkedHashMap<>();
        for (MallProductCardRspDTO card : enriched) {
            byHqId.put(card.getHqProductId(), card);
        }

        List<MallHomeProductGroupRspDTO> result = new ArrayList<>(rawGroups.size());
        for (HomeProductGroupDTO group : rawGroups) {
            List<MallProductCardRspDTO> groupProducts = new ArrayList<>();
            if (group.getHqProductIds() != null) {
                for (String idStr : group.getHqProductIds()) {
                    parseLongSafe(idStr).map(byHqId::get).ifPresent(groupProducts::add);
                }
            }
            result.add(MallHomeProductGroupRspDTO.builder()
                    .title(group.getTitle())
                    .products(groupProducts)
                    .build());
        }
        return result;
    }

    private List<MallProductCardRspDTO> enrichProductCards(
            List<ProductCard> cards, long effectiveStoreId, Long stockLocationId, MerchantSettings settings) {
        if (cards == null || cards.isEmpty()) {
            return new ArrayList<>();
        }
        ProductQueryApi productApi = productQueryApiProvider.getIfAvailable();
        StockApi stockApi = stockApiProvider.getIfAvailable();

        Map<Long, List<Long>> productSkuIds = new LinkedHashMap<>();
        Set<Long> allSkuIds = new LinkedHashSet<>();
        boolean queryStock = stockApi != null && stockLocationId != null && productApi != null;
        if (queryStock) {
            for (ProductCard card : cards) {
                Optional<ProductDetail> detail = productApi.detail(effectiveStoreId, card.getHqProductId());
                if (detail.isPresent() && detail.get().getSkus() != null) {
                    List<Long> onSaleSkus = detail.get().getSkus().stream()
                            .filter(s -> Boolean.TRUE.equals(s.getOnSale()))
                            .map(SellableSku::getSkuId)
                            .toList();
                    productSkuIds.put(card.getHqProductId(), onSaleSkus);
                    allSkuIds.addAll(onSaleSkus);
                }
            }
        }
        Map<Long, Integer> stockMap = (queryStock && !allSkuIds.isEmpty())
                ? stockApi.available(stockLocationId, allSkuIds)
                : Map.of();

        List<MallProductCardRspDTO> result = new ArrayList<>(cards.size());
        for (ProductCard card : cards) {
            List<String> labels = FulfillmentHintFormatter.fulfillmentLabels(
                    card.getFulfillmentType(), settings.expressEnabled(), settings.pickupEnabled());
            String presaleHint = FulfillmentHintFormatter.presaleHint(
                    card.getFulfillmentType(), card.getPresaleLeadMinutes());

            Integer totalStock = null;
            boolean soldOut = false;
            if (queryStock) {
                List<Long> skus = productSkuIds.get(card.getHqProductId());
                if (skus != null) {
                    int sum = 0;
                    for (Long skuId : skus) {
                        sum += Math.max(0, stockMap.getOrDefault(skuId, 0));
                    }
                    totalStock = sum;
                    soldOut = sum <= 0;
                }
            }
            result.add(MallConvert.toProductCardRsp(card, labels, presaleHint, totalStock, soldOut));
        }
        return result;
    }

    private static Optional<Long> parseLongSafe(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Long.parseLong(raw.trim()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
