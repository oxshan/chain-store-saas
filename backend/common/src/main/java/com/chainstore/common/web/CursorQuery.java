package com.chainstore.common.web;

import io.swagger.v3.oas.annotations.media.Schema;

/** 游标分页请求（查询参数）：{@code cursor}、{@code pageSize}。用于 C 端无限滚动列表。 */
public class CursorQuery {

    @Schema(description = "上一页响应里的 nextCursor；第一页不传")
    private String cursor;

    @Schema(description = "每页条数，最大 100", defaultValue = "20")
    private int pageSize = PageQuery.DEFAULT_PAGE_SIZE;

    public String getCursor() {
        return cursor;
    }

    public void setCursor(String cursor) {
        this.cursor = cursor == null || cursor.isBlank() ? null : cursor;
    }

    public int getPageSize() {
        return pageSize;
    }

    public void setPageSize(int pageSize) {
        this.pageSize = pageSize < 1 ? PageQuery.DEFAULT_PAGE_SIZE : Math.min(pageSize, PageQuery.MAX_PAGE_SIZE);
    }
}
