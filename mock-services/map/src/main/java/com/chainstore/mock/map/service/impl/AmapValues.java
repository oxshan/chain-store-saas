package com.chainstore.mock.map.service.impl;

import java.util.List;

/** 高德的字段约定：有值时是字符串，没有值时是空数组 {@code []}。 */
final class AmapValues {

    static final String STATUS_OK = "1";
    static final String INFO_OK = "OK";

    private AmapValues() {
    }

    static Object orEmpty(String value) {
        return value == null || value.isEmpty() ? List.of() : value;
    }

    static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
