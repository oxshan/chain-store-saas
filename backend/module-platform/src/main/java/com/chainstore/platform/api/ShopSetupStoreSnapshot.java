package com.chainstore.platform.api;

/**
 * 当前商户门店与总部仓的开店进度快照（由门店模块提供）。
 *
 * @param activeStoreCount             营业中门店数量（type=STORE 且 status=ACTIVE）
 * @param hasHqWarehouse               是否已存在总部仓（type=WAREHOUSE 且 is_hq_warehouse=1）
 * @param primaryStoreId               首个营业中门店 ID（无门店时为 null）
 * @param primaryStoreName             首个营业中门店名称
 * @param primaryStorePhone            首个营业中门店联系电话
 * @param primaryStoreAddress          首个营业中门店详细地址
 * @param primaryStoreProfileCompleted 首个营业中门店是否已补全地址与营业时间
 */
public record ShopSetupStoreSnapshot(
        int activeStoreCount,
        boolean hasHqWarehouse,
        Long primaryStoreId,
        String primaryStoreName,
        String primaryStorePhone,
        String primaryStoreAddress,
        boolean primaryStoreProfileCompleted) {

    public static final ShopSetupStoreSnapshot EMPTY = new ShopSetupStoreSnapshot(0, false, null, null, null, null, false);
}
