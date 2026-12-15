package com.chainstore.mall.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.mall.api.MallErrorCode;
import com.chainstore.mall.dto.BannerLinkDTO;
import com.chainstore.mall.dto.HomeBannerDTO;
import com.chainstore.mall.dto.HomeCategoryEntryDTO;
import com.chainstore.mall.dto.HomeConfigSaveReqDTO;
import com.chainstore.mall.dto.HomeProductGroupDTO;
import com.chainstore.mall.enums.BannerLinkType;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** 首页装修配置校验与规范化（数量上限、图片归属、链接协议安全）。 */
final class DecorationValidator {

    static final int MAX_BANNERS = 10;
    static final int MAX_CATEGORY_ENTRIES = 12;
    static final int MAX_PRODUCT_GROUPS = 10;
    static final int MAX_PRODUCTS_PER_GROUP = 50;

    private static final Pattern NUMERIC_ID = Pattern.compile("^[1-9][0-9]{0,18}$");
    private static final Pattern SAFE_KEY_CHARS = Pattern.compile("^[a-zA-Z0-9/_\\-.]+$");

    private DecorationValidator() {
    }

    static HomeConfigSaveReqDTO validateAndNormalize(long merchantId, HomeConfigSaveReqDTO req) {
        List<HomeBannerDTO> banners = validateBanners(merchantId, req.getBanners());
        List<HomeCategoryEntryDTO> categories = validateCategories(merchantId, req.getCategoryEntries());
        String notice = req.getNotice() == null ? null : req.getNotice().trim();
        if (notice != null && notice.isEmpty()) {
            notice = null;
        }
        List<HomeProductGroupDTO> groups = validateGroups(req.getProductGroups());
        return HomeConfigSaveReqDTO.builder()
                .banners(banners)
                .categoryEntries(categories)
                .notice(notice)
                .productGroups(groups)
                .build();
    }

    private static List<HomeBannerDTO> validateBanners(long merchantId, List<HomeBannerDTO> raw) {
        if (raw == null || raw.isEmpty()) {
            return new ArrayList<>();
        }
        if (raw.size() > MAX_BANNERS) {
            throw new BizException(MallErrorCode.DECORATION_BANNER_LIMIT, MAX_BANNERS);
        }
        List<HomeBannerDTO> result = new ArrayList<>(raw.size());
        for (HomeBannerDTO banner : raw) {
            String imageKey = validateImageKey(merchantId, banner.getImageKey(), true);
            BannerLinkDTO link = validateLink(banner.getLink());
            result.add(HomeBannerDTO.builder()
                    .imageKey(imageKey)
                    .title(trimToNull(banner.getTitle()))
                    .subtitle(trimToNull(banner.getSubtitle()))
                    .link(link)
                    .build());
        }
        return result;
    }

    private static List<HomeCategoryEntryDTO> validateCategories(long merchantId, List<HomeCategoryEntryDTO> raw) {
        if (raw == null || raw.isEmpty()) {
            return new ArrayList<>();
        }
        if (raw.size() > MAX_CATEGORY_ENTRIES) {
            throw new BizException(MallErrorCode.DECORATION_CATEGORY_LIMIT, MAX_CATEGORY_ENTRIES);
        }
        List<HomeCategoryEntryDTO> result = new ArrayList<>(raw.size());
        for (HomeCategoryEntryDTO entry : raw) {
            String categoryId = entry.getCategoryId() == null ? "" : entry.getCategoryId().trim();
            if (!NUMERIC_ID.matcher(categoryId).matches()) {
                throw new BizException(MallErrorCode.DECORATION_LINK_INVALID, "分类 ID 必须为数字");
            }
            String iconKey = validateImageKey(merchantId, entry.getIconKey(), false);
            result.add(HomeCategoryEntryDTO.builder()
                    .categoryId(categoryId)
                    .name(trimToNull(entry.getName()))
                    .iconKey(iconKey)
                    .build());
        }
        return result;
    }

    private static List<HomeProductGroupDTO> validateGroups(List<HomeProductGroupDTO> raw) {
        if (raw == null || raw.isEmpty()) {
            return new ArrayList<>();
        }
        if (raw.size() > MAX_PRODUCT_GROUPS) {
            throw new BizException(MallErrorCode.DECORATION_GROUP_LIMIT, MAX_PRODUCT_GROUPS);
        }
        List<HomeProductGroupDTO> result = new ArrayList<>(raw.size());
        for (HomeProductGroupDTO group : raw) {
            String title = group.getTitle() == null ? "" : group.getTitle().trim();
            if (title.isEmpty()) {
                throw new BizException(MallErrorCode.DECORATION_LINK_INVALID, "分组标题不能为空");
            }
            List<String> ids = group.getHqProductIds() == null ? List.of() : group.getHqProductIds();
            if (ids.size() > MAX_PRODUCTS_PER_GROUP) {
                throw new BizException(MallErrorCode.DECORATION_GROUP_PRODUCT_LIMIT, MAX_PRODUCTS_PER_GROUP);
            }
            Set<String> deduped = new LinkedHashSet<>();
            for (String rawId : ids) {
                String id = rawId == null ? "" : rawId.trim();
                if (!NUMERIC_ID.matcher(id).matches()) {
                    throw new BizException(MallErrorCode.DECORATION_LINK_INVALID, "商品 ID 必须为数字");
                }
                deduped.add(id);
            }
            result.add(HomeProductGroupDTO.builder()
                    .title(title)
                    .hqProductIds(new ArrayList<>(deduped))
                    .build());
        }
        return result;
    }

    static BannerLinkDTO validateLink(BannerLinkDTO link) {
        if (link == null || link.getType() == null || link.getType() == BannerLinkType.NONE) {
            return BannerLinkDTO.builder().type(BannerLinkType.NONE).build();
        }
        BannerLinkType type = link.getType();
        if (type == BannerLinkType.PRODUCT || type == BannerLinkType.CATEGORY) {
            String id = link.getId() == null ? "" : link.getId().trim();
            if (!NUMERIC_ID.matcher(id).matches()) {
                throw new BizException(MallErrorCode.DECORATION_LINK_INVALID,
                        type == BannerLinkType.PRODUCT ? "商品 ID 必须为数字" : "分类 ID 必须为数字");
            }
            return BannerLinkDTO.builder().type(type).id(id).build();
        }
        // URL 类型：仅允许 http://、https:// 或站内相对路径（单斜杠开头，禁止 //、javascript:、data: 等）
        String url = link.getUrl() == null ? "" : link.getUrl().trim();
        if (url.isEmpty()) {
            throw new BizException(MallErrorCode.DECORATION_LINK_INVALID, "链接地址不能为空");
        }
        validateSafeUrl(url);
        return BannerLinkDTO.builder().type(BannerLinkType.URL).url(url).build();
    }

    static void validateSafeUrl(String url) {
        if (containsControlOrWhitespace(url)) {
            throw new BizException(MallErrorCode.DECORATION_LINK_INVALID, "链接包含非法空白或控制字符");
        }
        if (url.startsWith("/")) {
            if (url.startsWith("//") || url.startsWith("/\\")) {
                throw new BizException(MallErrorCode.DECORATION_LINK_INVALID, "不允许协议相对地址");
            }
            return;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            throw new BizException(MallErrorCode.DECORATION_LINK_INVALID, "仅支持 http://、https:// 或站内相对路径");
        }
        try {
            URI uri = URI.create(url);
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw new BizException(MallErrorCode.DECORATION_LINK_INVALID, "链接缺少有效域名");
            }
        } catch (IllegalArgumentException e) {
            throw new BizException(MallErrorCode.DECORATION_LINK_INVALID, "链接格式不正确");
        }
    }

    static String validateImageKey(long merchantId, String rawKey, boolean required) {
        String key = rawKey == null ? "" : rawKey.trim();
        if (key.isEmpty()) {
            if (required) {
                throw new BizException(MallErrorCode.DECORATION_IMAGE_KEY_INVALID);
            }
            return null;
        }
        if (containsControlOrWhitespace(key) || key.contains("..")) {
            throw new BizException(MallErrorCode.DECORATION_IMAGE_KEY_INVALID);
        }
        String lower = key.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            try {
                URI uri = URI.create(key);
                if (uri.getHost() == null || uri.getHost().isBlank()) {
                    throw new BizException(MallErrorCode.DECORATION_IMAGE_KEY_INVALID);
                }
                return key;
            } catch (IllegalArgumentException e) {
                throw new BizException(MallErrorCode.DECORATION_IMAGE_KEY_INVALID);
            }
        }
        String ownPrefix = "merchants/" + merchantId + "/";
        String ownPublicPrefix = "public/merchants/" + merchantId + "/";
        if ((key.startsWith(ownPrefix) || key.startsWith(ownPublicPrefix))
                && SAFE_KEY_CHARS.matcher(key).matches()) {
            return key;
        }
        throw new BizException(MallErrorCode.DECORATION_IMAGE_KEY_INVALID);
    }

    private static boolean containsControlOrWhitespace(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= 0x20 || c == 0x7F) {
                return true;
            }
        }
        return false;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
