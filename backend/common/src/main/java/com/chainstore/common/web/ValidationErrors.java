package com.chainstore.common.web;

import java.util.List;

/** 参数校验失败时的 {@code data}：{@code {"errors":[{"field":"skus[0].price","message":"必须大于 0"}]}}。 */
public record ValidationErrors(List<FieldError> errors) {

    /**
     * @param field   出错字段的路径；不属于某个字段的错误为 null
     * @param message 提示
     */
    public record FieldError(String field, String message) {
    }
}
