package com.chainstore.common.region;

/**
 * 行政区划（{@code sys_region}）。
 *
 * @param code       区划编码（6 位）
 * @param parentCode 上级编码；省级为 {@value RegionService#ROOT}
 * @param name       名称
 * @param level      1 省 / 2 市 / 3 区
 * @param leaf       是否末级（没有下级）。区县都是末级；不设区的市（东莞、中山、儋州）也是末级
 */
public record Region(String code, String parentCode, String name, int level, boolean leaf) {

    public static final int LEVEL_PROVINCE = 1;
    public static final int LEVEL_CITY = 2;
    public static final int LEVEL_DISTRICT = 3;
}
