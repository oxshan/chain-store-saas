package com.chainstore.store.api;

/**
 * 库存点（门店 / 仓库）的摘要，供其他模块展示和校验用。
 *
 * @param type   STORE / WAREHOUSE
 * @param status ACTIVE / DISABLED
 */
public record LocationSummary(Long id, String name, String code, String type, String status) {
}
