package com.chainstore.common.web;

/**
 * 一个排序项。
 *
 * @param field     接口字段名（camelCase），已通过白名单校验
 * @param ascending 是否升序
 */
public record SortOrder(String field, boolean ascending) {

    public static SortOrder asc(String field) {
        return new SortOrder(field, true);
    }

    public static SortOrder desc(String field) {
        return new SortOrder(field, false);
    }
}
