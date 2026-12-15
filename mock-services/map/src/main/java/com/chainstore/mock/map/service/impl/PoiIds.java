package com.chainstore.mock.map.service.impl;

/** 对外的 POI ID：高德的 POI ID 是 10 位字母数字（如 B000A7BD6C），测试 POI 用 {@code MOCK} + 6 位序号。 */
final class PoiIds {

    private PoiIds() {
    }

    static String of(long id) {
        return String.format("MOCK%06d", id);
    }
}
