package com.chainstore.platform.api;

/**
 * 店铺（商户）的对外引用：C 端按路径里的 shopCode 进入店铺时用。
 *
 * @param merchantId 商户 ID
 * @param shopCode   店铺入口编码
 * @param name       商户名称
 * @param active     是否营业中（{@code ACTIVE}）；停用的商户商城不可访问（PRD M0）
 */
public record ShopRef(long merchantId, String shopCode, String name, boolean active) {
}
