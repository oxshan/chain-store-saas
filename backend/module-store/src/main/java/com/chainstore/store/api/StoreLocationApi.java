package com.chainstore.store.api;

/** 门店 / 库存点对其他模块暴露的接口。所有方法都在<b>当前商户上下文</b>里执行。 */
public interface StoreLocationApi {

    /**
     * 创建商户的默认门店（单店商户开通时调用），同时写入总分关系。在调用方的事务里执行。
     * 地址、营业时间等留空，由商户在后台补全。
     *
     * @param name  门店名称
     * @param phone 联系电话，可为 null
     * @return 库存点 ID（store_location.id）
     */
    long createDefaultStore(String name, String phone);

    /** 当前商户的库存点数量（门店 + 仓库，含已停用的），用于套餐限额。 */
    int countLocations();
}
