package com.chainstore.mall.controller;

import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.CursorPageResult;
import com.chainstore.common.web.CursorQuery;
import com.chainstore.mall.dto.MallCategoryRspDTO;
import com.chainstore.mall.dto.MallHomeRspDTO;
import com.chainstore.mall.dto.MallLocationHintRspDTO;
import com.chainstore.mall.dto.MallProductCardRspDTO;
import com.chainstore.mall.dto.MallProductDetailRspDTO;
import com.chainstore.mall.dto.MallShopSummaryRspDTO;
import com.chainstore.mall.dto.MallStoreRspDTO;
import com.chainstore.mall.service.MallBrowseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** C 端店铺入口与浏览聚合接口（免登录；与 module-platform / module-product / module-store 路径完全分离无冲突）。 */
@Tag(name = "C 端浏览与首页", description = "公开免登录，按 shopCode 解析商户上下文；停用商户返回 111001，不存在返回 113001")
@RestController
@SecurityRequirements
@RequestMapping("/api/mall/v1/{shopCode}")
public class MallBrowseController {

    private final MallBrowseService mallBrowseService;

    public MallBrowseController(MallBrowseService mallBrowseService) {
        this.mallBrowseService = mallBrowseService;
    }

    @Operation(summary = "店铺摘要与能力配置", description = "返回经营模式、库存模式、履约开关、公告、是否需选门店及默认门店")
    @GetMapping("/shop/summary")
    public ApiResponse<MallShopSummaryRspDTO> shopSummary(@PathVariable String shopCode) {
        return ApiResponse.ok(mallBrowseService.shopSummary(shopCode));
    }

    @Operation(summary = "营业中门店列表", description = "传 lat/lng 时按距离升序排序，无坐标排最后；支持城市与关键词筛选，附高德地图打开链接")
    @GetMapping("/stores")
    public ApiResponse<List<MallStoreRspDTO>> listStores(
            @PathVariable String shopCode,
            @Parameter(description = "顾客定位纬度（GCJ-02）") @RequestParam(required = false) BigDecimal lat,
            @Parameter(description = "顾客定位经度（GCJ-02）") @RequestParam(required = false) BigDecimal lng,
            @Parameter(description = "城市编码或城市名称") @RequestParam(required = false) String city,
            @Parameter(description = "门店名称或地址关键词") @RequestParam(required = false) String keyword) {
        return ApiResponse.ok(mallBrowseService.listStores(shopCode, lat, lng, city, keyword));
    }

    @Operation(summary = "坐标逆地理编码", description = "地图服务未启用时优雅降级返回空字段，不阻断浏览")
    @GetMapping("/location/reverse")
    public ApiResponse<MallLocationHintRspDTO> reverseLocation(
            @PathVariable String shopCode,
            @RequestParam BigDecimal lat,
            @RequestParam BigDecimal lng) {
        return ApiResponse.ok(mallBrowseService.reverseLocation(shopCode, lat, lng));
    }

    @Operation(summary = "IP 定位城市", description = "地图服务未启用时优雅降级返回空字段")
    @GetMapping("/location/ip")
    public ApiResponse<MallLocationHintRspDTO> locateByIp(
            @PathVariable String shopCode, HttpServletRequest request) {
        return ApiResponse.ok(mallBrowseService.locateByIp(shopCode, extractClientIp(request)));
    }

    @Operation(summary = "店铺首页聚合", description = "聚合店铺摘要、当前门店、轮播、公告、分类入口与按门店解析好的首页商品分组")
    @GetMapping("/home")
    public ApiResponse<MallHomeRspDTO> home(
            @PathVariable String shopCode,
            @Parameter(description = "当前选择的门店 ID，可选") @RequestParam(required = false) Long storeId) {
        return ApiResponse.ok(mallBrowseService.home(shopCode, storeId));
    }

    @Operation(summary = "商品分类树（聚合浏览）")
    @GetMapping("/catalog/categories")
    public ApiResponse<List<MallCategoryRspDTO>> categories(@PathVariable String shopCode) {
        return ApiResponse.ok(mallBrowseService.categories(shopCode));
    }

    @Operation(summary = "门店在售商品列表（含实时库存与售罄标记）", description = "无限滚动；按所选门店路由库存点补全可售库存与 soldOut")
    @GetMapping("/catalog/products")
    public ApiResponse<CursorPageResult<MallProductCardRspDTO>> listProducts(
            @PathVariable String shopCode,
            @Parameter(description = "当前选择的门店 ID，可选") @RequestParam(required = false) Long storeId,
            @Parameter(description = "分类 ID，可选") @RequestParam(required = false) Long categoryId,
            @ParameterObject CursorQuery query) {
        return ApiResponse.ok(mallBrowseService.listProducts(
                shopCode, storeId, categoryId, query.getCursor(), query.getPageSize()));
    }

    @Operation(summary = "商品详情（含各 SKU 实时库存与提前预订提示）")
    @GetMapping("/catalog/products/{hqProductId}")
    public ApiResponse<MallProductDetailRspDTO> productDetail(
            @PathVariable String shopCode,
            @PathVariable long hqProductId,
            @Parameter(description = "当前选择的门店 ID，可选") @RequestParam(required = false) Long storeId) {
        return ApiResponse.ok(mallBrowseService.productDetail(shopCode, storeId, hqProductId));
    }

    private static String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int comma = forwarded.indexOf(',');
            return (comma > 0 ? forwarded.substring(0, comma) : forwarded).trim();
        }
        return request.getRemoteAddr();
    }
}
