package com.chainstore.common.web;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.util.List;
import java.util.function.Function;

/**
 * 页码分页响应：{@code {list, pageNo, pageSize, total}}。
 *
 * @param total 总条数；是数量不是 ID，按数字输出
 */
public record PageResult<T>(
        List<T> list,
        int pageNo,
        int pageSize,
        @JsonFormat(shape = JsonFormat.Shape.NUMBER) long total) {

    public PageResult {
        list = list == null ? List.of() : List.copyOf(list);
    }

    public static <T> PageResult<T> of(List<T> list, PageQuery query, long total) {
        return new PageResult<>(list, query.getPageNo(), query.getPageSize(), total);
    }

    public static <T> PageResult<T> empty(PageQuery query) {
        return of(List.of(), query, 0);
    }

    /** 从 MyBatis-Plus 的分页结果转换，并把每条记录映射成 DTO。 */
    public static <E, T> PageResult<T> of(IPage<E> page, Function<? super E, ? extends T> mapper) {
        List<T> list = page.getRecords().stream().<T>map(mapper).toList();
        return new PageResult<>(list, (int) page.getCurrent(), (int) page.getSize(), page.getTotal());
    }
}
