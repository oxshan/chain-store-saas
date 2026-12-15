package com.chainstore.common.web;

import java.util.List;
import java.util.function.Function;

/**
 * 游标分页响应：{@code {list, nextCursor, hasMore}}。
 *
 * @param nextCursor 下一页的游标；没有下一页时为 null
 */
public record CursorPageResult<T>(List<T> list, String nextCursor, boolean hasMore) {

    public CursorPageResult {
        list = list == null ? List.of() : List.copyOf(list);
    }

    /**
     * 用"多查一条"的方式构造：查询时取 {@code pageSize + 1} 条，多出来的那条只用于判断是否还有下一页。
     *
     * @param fetched     查询结果（最多 pageSize + 1 条）
     * @param pageSize    每页条数
     * @param cursorOf    从本页最后一条记录生成下一页游标（通常用 {@link CursorCodec#encode}）
     * @param mapper      记录 → DTO
     */
    public static <E, T> CursorPageResult<T> of(
            List<E> fetched, int pageSize, Function<? super E, String> cursorOf, Function<? super E, ? extends T> mapper) {
        boolean hasMore = fetched.size() > pageSize;
        List<E> page = hasMore ? fetched.subList(0, pageSize) : fetched;
        String next = hasMore ? cursorOf.apply(page.get(page.size() - 1)) : null;
        return new CursorPageResult<>(page.stream().<T>map(mapper).toList(), next, hasMore);
    }
}
