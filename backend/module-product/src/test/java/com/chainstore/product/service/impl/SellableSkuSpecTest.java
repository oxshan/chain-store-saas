package com.chainstore.product.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import com.chainstore.common.error.BizException;
import com.chainstore.product.api.ProductErrorCode;
import com.chainstore.product.api.dto.SellableSku;
import com.chainstore.product.bo.SellableProductBO;
import com.chainstore.product.bo.SellableSkuBO;
import com.chainstore.product.enums.OwnerType;
import com.chainstore.product.enums.ProductStatus;
import com.chainstore.product.enums.SkuStatus;
import com.chainstore.product.model.Product;
import com.chainstore.product.model.Sku;
import com.chainstore.product.service.CatalogReadService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class SellableSkuSpecTest {

    private final CatalogReadService catalog = mock(CatalogReadService.class);
    private final SellableSkuApiImpl skus = new SellableSkuApiImpl(catalog);
    private final ProductQueryApiImpl products = new ProductQueryApiImpl(catalog, null);

    @Test
    void bothQueriesUseTheSelectedCopyAndKeepDisplayOrderIndependentOfJsonOrder() {
        SellableProductBO first = product(10, 101, 1001, "{\"口味\":\"海盐\",\"尺寸\":\"6寸\"}", "6寸 / 海盐");
        SellableProductBO second = product(20, 102, 1002, "{\"尺寸\":\"8寸\",\"口味\":\"红茶\"}", "8寸 / 红茶");
        givenStore(10, first);
        givenStore(20, second);

        assertThat(bothQueries(10)).allSatisfy(sku -> {
            assertThat(sku.getProductId()).isEqualTo(101L);
            assertThat(sku.getSkuId()).isEqualTo(1001L);
            assertThat(sku.requireSpec()).isEqualTo(Map.of("尺寸", "6寸", "口味", "海盐"));
            assertThat(sku.getSpecText()).isEqualTo("6寸 / 海盐");
        });
        assertThat(bothQueries(20)).allSatisfy(sku -> {
            assertThat(sku.getSkuId()).isEqualTo(1002L);
            assertThat(sku.requireSpec()).isEqualTo(Map.of("尺寸", "8寸", "口味", "红茶"));
        });
        assertThat(skus.resolve(List.of(2L), 30)).isEmpty();
        assertThat(products.detail(30, 1)).isEmpty();
    }

    @Test
    void sharedSingleSkuKeepsBothDimensionsEvenWhenTheirValuesMatch() {
        SellableProductBO shared = product(0, 1, 2, "{\"夹心\":\"芒果\",\"口味\":\"芒果\"}", "芒果 / 芒果");
        for (long store : List.of(10L, 20L)) {
            givenStore(store, shared);
            assertThat(bothQueries(store)).allSatisfy(sku -> {
                assertThat(sku.getSkuId()).isEqualTo(sku.getHqSkuId()).isEqualTo(2L);
                assertThat(sku.getSpec()).isEqualTo(Map.of("夹心", "芒果", "口味", "芒果"));
                assertThat(sku.getSpecText()).isEqualTo("芒果 / 芒果");
            });
        }
    }

    @Test
    void onlyAnExplicitEmptyObjectAndEmptyTextMeanNoDimensions() {
        givenStore(10, product(0, 1, 2, "{}", ""));
        assertThat(bothQueries(10)).allSatisfy(sku -> {
            assertThat(sku.requireSpec()).isEmpty();
            assertThat(sku.getSpecText()).isEmpty();
        });
    }

    @Test
    void displayOnlyRowsRemainReadableButCannotSupplySnapshotSpecs() {
        givenStore(10, product(0, 1, 2, "{}", "6寸"));
        assertThat(bothQueries(10)).allSatisfy(sku -> {
            assertThat(sku.getSpecText()).isEqualTo("6寸");
            assertThat(sku.getSpec()).isNull();
            assertThatExceptionOfType(BizException.class).isThrownBy(sku::requireSpec)
                    .satisfies(error -> assertThat(error.errorCode()).isEqualTo(ProductErrorCode.PRODUCT_UNAVAILABLE));
        });
    }

    @ParameterizedTest
    @MethodSource("invalidSpecs")
    void rejectsMissingOrAmbiguousData(String json, String text) {
        givenStore(10, product(0, 1, 2, json, text));
        assertUnavailable();
    }

    static Stream<Arguments> invalidSpecs() {
        return Stream.of(Arguments.of(null, ""), Arguments.of("", ""), Arguments.of("null", ""),
                Arguments.of("{}", null), Arguments.of("{", ""), Arguments.of("[]", ""),
                Arguments.of("{\"尺寸\":\"6寸\"}", ""), Arguments.of("{\" \":\"6寸\"}", "6寸"),
                Arguments.of("{\"尺寸\":null}", "6寸"), Arguments.of("{\"尺寸\":6}", "6"),
                Arguments.of("{\"尺寸\":\" \"}", "6寸"), Arguments.of("{\"尺寸\":\"8寸\",\"尺寸\":\"6寸\"}", "6寸"));
    }

    @Test
    void rejectsSkuLinkedToAnotherMerchantStoreOrProduct() {
        SellableProductBO copy = product(10, 101, 1001, "{\"尺寸\":\"6寸\"}", "6寸");
        Sku sku = spy(copy.getSkus().getFirst());
        copy.setSkus(List.of(sku));
        givenStore(10, copy);
        sku.setProductId(102L);
        assertUnavailable();
        sku.setProductId(101L);
        sku.setLocationId(20L);
        assertUnavailable();
        sku.setLocationId(10L);
        when(sku.getMerchantId()).thenReturn(99L);
        assertUnavailable();
    }

    private void assertUnavailable() {
        assertThatExceptionOfType(BizException.class).isThrownBy(() -> skus.resolve(List.of(2L), 10))
                .satisfies(error -> assertThat(error.errorCode()).isEqualTo(ProductErrorCode.PRODUCT_UNAVAILABLE));
        assertThatExceptionOfType(BizException.class).isThrownBy(() -> products.detail(10, 1))
                .satisfies(error -> assertThat(error.errorCode()).isEqualTo(ProductErrorCode.PRODUCT_UNAVAILABLE));
    }

    private List<SellableSku> bothQueries(long store) {
        return List.of(skus.resolve(List.of(2L), store).get(2L), products.detail(store, 1).orElseThrow().getSkus().getFirst());
    }

    private void givenStore(long store, SellableProductBO product) {
        when(catalog.resolveSkus(List.of(2L), store)).thenReturn(List.of(new SellableSkuBO(product.getSkus().getFirst(), product)));
        when(catalog.findOnSale(store, 1)).thenReturn(Optional.of(product));
    }

    private static SellableProductBO product(long location, long productId, long skuId, String json, String text) {
        Product hq = new Product();
        hq.setId(1L);
        hq.setOwnerType(OwnerType.HQ);
        hq.setLocationId(0L);
        hq.setStatus(ProductStatus.ON_SALE);
        Product actual = hq;
        if (location != 0) {
            actual = new Product();
            actual.setId(productId);
            actual.setOwnerType(OwnerType.BRANCH);
            actual.setLocationId(location);
            actual.setSourceProductId(hq.getId());
            actual.setStatus(ProductStatus.ON_SALE);
        }
        Sku sku = new Sku();
        sku.setId(skuId);
        sku.setOwnerType(actual.getOwnerType());
        sku.setLocationId(location);
        sku.setProductId(productId);
        sku.setSourceSkuId(location == 0 ? 0L : 2L);
        sku.setStatus(SkuStatus.ACTIVE);
        sku.setPrice(19800L);
        sku.setOriginalPrice(23800L);
        sku.setSpecJson(json);
        sku.setSpecText(text);
        return SellableProductBO.builder().hq(hq).product(actual).skus(List.of(sku)).build();
    }
}
