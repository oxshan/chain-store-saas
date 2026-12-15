package com.chainstore.common.tenant;

import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.LongValue;

/**
 * 多租户插件的处理器：商户业务表的 SQL 一律加上 {@code merchant_id = 当前商户}；
 * 忽略清单里的平台级表不加。没有商户上下文时抛 {@link MissingMerchantContextException}。
 */
public class MerchantTenantLineHandler implements TenantLineHandler {

    private final String column;
    private final Set<String> exact = new HashSet<>();
    private final List<String> prefixes;

    public MerchantTenantLineHandler(TenantProperties properties) {
        this.column = properties.column();
        List<String> prefixList = new java.util.ArrayList<>();
        for (String table : properties.ignoreTables()) {
            String name = normalize(table);
            if (name.endsWith("*")) {
                prefixList.add(name.substring(0, name.length() - 1));
            } else {
                exact.add(name);
            }
        }
        this.prefixes = List.copyOf(prefixList);
    }

    @Override
    public Expression getTenantId() {
        return new LongValue(MerchantContext.require());
    }

    @Override
    public String getTenantIdColumn() {
        return column;
    }

    @Override
    public boolean ignoreTable(String tableName) {
        String name = normalize(tableName);
        if (exact.contains(name)) {
            return true;
        }
        for (String prefix : prefixes) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(String tableName) {
        String name = tableName.trim().replace("`", "");
        int dot = name.lastIndexOf('.');
        if (dot >= 0) {
            name = name.substring(dot + 1);
        }
        return name.toLowerCase(Locale.ROOT);
    }
}
