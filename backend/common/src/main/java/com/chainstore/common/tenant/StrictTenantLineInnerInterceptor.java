package com.chainstore.common.tenant;

import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import java.util.List;
import net.sf.jsqlparser.schema.Column;
import net.sf.jsqlparser.statement.insert.Insert;
import net.sf.jsqlparser.statement.update.Update;
import net.sf.jsqlparser.statement.update.UpdateSet;

/**
 * 在官方多租户插件之上加一道限制：商户业务表的 INSERT / UPDATE 语句里不允许自己写 {@code merchant_id}。
 *
 * <p>官方插件发现 INSERT 已经带了商户列就不再注入，于是语句里写什么就存什么——这会把数据写进别的商户；
 * UPDATE 里 {@code SET merchant_id = ?} 则能把数据"搬"到别的商户。这两种写法这里直接拒绝，
 * 商户列只能由插件按当前上下文写入。
 */
public class StrictTenantLineInnerInterceptor extends TenantLineInnerInterceptor {

    public StrictTenantLineInnerInterceptor(TenantLineHandler handler) {
        super(handler);
    }

    @Override
    protected void processInsert(Insert insert, int index, String sql, Object obj) {
        if (!getTenantLineHandler().ignoreTable(insert.getTable().getName())) {
            rejectIfTenantColumn(insert.getColumns(), "INSERT", insert.getTable().getName());
        }
        super.processInsert(insert, index, sql, obj);
    }

    @Override
    protected void processUpdate(Update update, int index, String sql, Object obj) {
        if (!getTenantLineHandler().ignoreTable(update.getTable().getName()) && update.getUpdateSets() != null) {
            for (UpdateSet set : update.getUpdateSets()) {
                rejectIfTenantColumn(set.getColumns(), "UPDATE", update.getTable().getName());
            }
        }
        super.processUpdate(update, index, sql, obj);
    }

    private void rejectIfTenantColumn(List<Column> columns, String kind, String table) {
        if (columns == null) {
            return;
        }
        String tenantColumn = getTenantLineHandler().getTenantIdColumn();
        for (Column column : columns) {
            if (tenantColumn.equalsIgnoreCase(column.getColumnName().replace("`", ""))) {
                throw new IllegalStateException(kind + " " + table + " 语句里不允许自己写 " + tenantColumn
                        + "，该列由多租户插件按当前商户上下文写入");
            }
        }
    }
}
