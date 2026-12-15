package com.chainstore.common.tenant;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 多租户配置。
 *
 * @param column       商户列名
 * @param ignoreTables 不加商户条件的平台级表；以 {@code *} 结尾表示前缀匹配（如 {@code plat_*}）。
 *                     默认值取自 docs/architecture/data-model.md 第 0 节，新增平台级表时先改文档再改这里
 */
@ConfigurationProperties("chainstore.tenant")
public record TenantProperties(String column, List<String> ignoreTables) {

    /** data-model 第 0 节：多租户插件忽略清单（平台级表，无 merchant_id）。 */
    public static final List<String> DEFAULT_IGNORE_TABLES = List.of(
            "plat_*",
            "auth_staff_account",
            "auth_customer",
            "auth_customer_address",
            "sys_region",
            "sys_sms_log",
            "sys_notification_log",
            "ful_logistics_company",
            "ful_track_notify_log",
            "pay_notify_log");

    public TenantProperties {
        column = column == null || column.isBlank() ? "merchant_id" : column;
        ignoreTables = ignoreTables == null || ignoreTables.isEmpty() ? DEFAULT_IGNORE_TABLES : List.copyOf(ignoreTables);
    }
}
