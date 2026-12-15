package com.chainstore.mall.service;

import com.chainstore.common.web.CursorPageResult;
import com.chainstore.mall.dto.MallCategoryRspDTO;
import com.chainstore.mall.dto.MallHomeRspDTO;
import com.chainstore.mall.dto.MallLocationHintRspDTO;
import com.chainstore.mall.dto.MallProductCardRspDTO;
import com.chainstore.mall.dto.MallProductDetailRspDTO;
import com.chainstore.mall.dto.MallShopSummaryRspDTO;
import com.chainstore.mall.dto.MallStoreRspDTO;
import java.math.BigDecimal;
import java.util.List;

/** C 端店铺入口与浏览聚合服务（免登录，按 shopCode 解析商户上下文）。 */
public interface MallBrowseService {

    /** 店铺基本信息与能力摘要。 */
    MallShopSummaryRspDTO shopSummary(String shopCode);

    /** 营业中门店列表，支持定位距离排序、城市与关键词筛选。 */
    List<MallStoreRspDTO> listStores(String shopCode, BigDecimal lat, BigDecimal lng, String city, String keyword);

    /** 坐标逆地理编码（地图服务未启用时优雅降级返回空字段）。 */
    MallLocationHintRspDTO reverseLocation(String shopCode, BigDecimal lat, BigDecimal lng);

    /** IP 定位城市（地图服务未启用时优雅降级返回空字段）。 */
    MallLocationHintRspDTO locateByIp(String shopCode, String clientIp);

    /** C 端首页聚合（店铺摘要、当前门店、轮播、公告、分类入口、解析好价格与库存的商品分组）。 */
    MallHomeRspDTO home(String shopCode, Long storeId);

    /** 商品分类树。 */
    List<MallCategoryRspDTO> categories(String shopCode);

    /** 在售商品无限滚动列表（按所选门店路由库存点补全库存与售罄标记）。 */
    CursorPageResult<MallProductCardRspDTO> listProducts(
            String shopCode, Long storeId, Long categoryId, String cursor, int pageSize);

    /** 商品详情（补全各 SKU 实时可售库存、履约方式与提前预订提示）。 */
    MallProductDetailRspDTO productDetail(String shopCode, Long storeId, long hqProductId);
}
