package com.chainstore.store.api;

import java.util.Collection;
import java.util.List;

/**
 * 查询当前商户（{@code MerchantContext}）的库存点。只读；门店的增删改由门店模块自己的接口负责。
 * 没有商户上下文时抛 {@code MissingMerchantContextException}。
 */
public interface LocationQueryApi {

    /** 当前商户的全部库存点（含已停用），按编码排序。 */
    List<LocationSummary> listAll();

    /** 按 ID 查当前商户的库存点，按编码排序；不存在或属于别的商户的 ID 被忽略。 */
    List<LocationSummary> findByIds(Collection<Long> ids);
}
