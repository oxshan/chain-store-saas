package com.chainstore.mall.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.mall.api.MallErrorCode;
import com.chainstore.mall.dto.BannerLinkDTO;
import com.chainstore.mall.dto.HomeBannerDTO;
import com.chainstore.mall.dto.HomeCategoryEntryDTO;
import com.chainstore.mall.dto.HomeConfigSaveReqDTO;
import com.chainstore.mall.dto.HomeProductGroupDTO;
import com.chainstore.mall.enums.BannerLinkType;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DecorationValidatorTest {

    private static final long MERCHANT_ID = 1001L;

    @Test
    void acceptsValidConfigAndNormalizesFields() {
        HomeConfigSaveReqDTO req = HomeConfigSaveReqDTO.builder()
                .banners(List.of(
                        HomeBannerDTO.builder()
                                .imageKey("merchants/1001/decoration/banner1.png")
                                .title("  冬日烘焙季  ")
                                .link(BannerLinkDTO.builder().type(BannerLinkType.PRODUCT).id(" 8801 ").build())
                                .build(),
                        HomeBannerDTO.builder()
                                .imageKey("https://cdn.example.com/b2.jpg")
                                .link(BannerLinkDTO.builder().type(BannerLinkType.URL).url("/s/demo/stores").build())
                                .build()))
                .categoryEntries(List.of(HomeCategoryEntryDTO.builder()
                        .categoryId("2001")
                        .name(" 生日蛋糕 ")
                        .iconKey("merchants/1001/decoration/cat1.webp")
                        .build()))
                .notice("  全店满 200 减 20  ")
                .productGroups(List.of(HomeProductGroupDTO.builder()
                        .title(" 本店热卖 ")
                        .hqProductIds(List.of("3001", "3002", "3001"))
                        .build()))
                .build();

        HomeConfigSaveReqDTO normalized = DecorationValidator.validateAndNormalize(MERCHANT_ID, req);

        assertThat(normalized.getNotice()).isEqualTo("全店满 200 减 20");
        assertThat(normalized.getBanners()).hasSize(2);
        assertThat(normalized.getBanners().getFirst().getTitle()).isEqualTo("冬日烘焙季");
        assertThat(normalized.getBanners().getFirst().getLink().getId()).isEqualTo("8801");
        assertThat(normalized.getProductGroups().getFirst().getTitle()).isEqualTo("本店热卖");
        assertThat(normalized.getProductGroups().getFirst().getHqProductIds()).containsExactly("3001", "3002");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(1)",
            "JAVASCRIPT:alert(1)",
            "vbscript:msgbox(1)",
            "data:text/html,<script>alert(1)</script>",
            "//evil.example.com/phish",
            "/\\evil.example.com",
            "ftp://example.com/a",
            "https://example.com/a b"
    })
    void rejectsUnsafeBannerUrls(String unsafeUrl) {
        HomeConfigSaveReqDTO req = HomeConfigSaveReqDTO.builder()
                .banners(List.of(HomeBannerDTO.builder()
                        .imageKey("merchants/1001/decoration/b.png")
                        .link(BannerLinkDTO.builder().type(BannerLinkType.URL).url(unsafeUrl).build())
                        .build()))
                .build();

        assertThatThrownBy(() -> DecorationValidator.validateAndNormalize(MERCHANT_ID, req))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(MallErrorCode.DECORATION_LINK_INVALID);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "merchants/2002/decoration/stolen.png",
            "merchants/1001/../2002/stolen.png",
            "javascript:alert(1)",
            "relative/path.png"
    })
    void rejectsForeignOrInvalidImageKeys(String badKey) {
        HomeConfigSaveReqDTO req = HomeConfigSaveReqDTO.builder()
                .banners(List.of(HomeBannerDTO.builder()
                        .imageKey(badKey)
                        .link(BannerLinkDTO.builder().type(BannerLinkType.NONE).build())
                        .build()))
                .build();

        assertThatThrownBy(() -> DecorationValidator.validateAndNormalize(MERCHANT_ID, req))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(MallErrorCode.DECORATION_IMAGE_KEY_INVALID);
    }

    @Test
    void enforcesCollectionLimits() {
        List<HomeBannerDTO> tooManyBanners = IntStream.range(0, 11)
                .mapToObj(i -> HomeBannerDTO.builder().imageKey("merchants/1001/b" + i + ".png").build())
                .toList();
        assertThatThrownBy(() -> DecorationValidator.validateAndNormalize(
                MERCHANT_ID, HomeConfigSaveReqDTO.builder().banners(tooManyBanners).build()))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(MallErrorCode.DECORATION_BANNER_LIMIT);

        List<HomeCategoryEntryDTO> tooManyCats = IntStream.range(0, 13)
                .mapToObj(i -> HomeCategoryEntryDTO.builder().categoryId(String.valueOf(100 + i)).build())
                .toList();
        assertThatThrownBy(() -> DecorationValidator.validateAndNormalize(
                MERCHANT_ID, HomeConfigSaveReqDTO.builder().categoryEntries(tooManyCats).build()))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(MallErrorCode.DECORATION_CATEGORY_LIMIT);

        List<HomeProductGroupDTO> tooManyGroups = IntStream.range(0, 11)
                .mapToObj(i -> HomeProductGroupDTO.builder().title("分组" + i).build())
                .toList();
        assertThatThrownBy(() -> DecorationValidator.validateAndNormalize(
                MERCHANT_ID, HomeConfigSaveReqDTO.builder().productGroups(tooManyGroups).build()))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).errorCode())
                .isEqualTo(MallErrorCode.DECORATION_GROUP_LIMIT);
    }
}
