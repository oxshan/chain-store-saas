package com.chainstore.common.geo.enums;

import java.util.Map;

/** 地理编码的匹配级别（对应高德"地理编码匹配级别列表"）。 */
public enum GeoMatchLevel {

    COUNTRY,
    PROVINCE,
    CITY,
    DISTRICT,
    DEVELOPMENT_ZONE,
    TOWNSHIP,
    VILLAGE,
    BUSINESS_AREA,
    ROAD,
    INTERSECTION,
    POI,
    HOUSE_NUMBER,
    UNIT,
    FLOOR,
    ROOM,
    BUS_STATION,
    ADDRESS,
    ALLEY,
    RESIDENTIAL,
    UNKNOWN;

    private static final Map<String, GeoMatchLevel> AMAP = Map.ofEntries(
            Map.entry("国家", COUNTRY), Map.entry("省", PROVINCE), Map.entry("市", CITY), Map.entry("区县", DISTRICT),
            Map.entry("开发区", DEVELOPMENT_ZONE), Map.entry("乡镇", TOWNSHIP), Map.entry("村庄", VILLAGE),
            Map.entry("热点商圈", BUSINESS_AREA), Map.entry("道路", ROAD), Map.entry("道路交叉路口", INTERSECTION),
            Map.entry("兴趣点", POI), Map.entry("门牌号", HOUSE_NUMBER), Map.entry("单元号", UNIT), Map.entry("楼层", FLOOR),
            Map.entry("房间", ROOM), Map.entry("公交地铁站点", BUS_STATION), Map.entry("门址", ADDRESS), Map.entry("小巷", ALLEY),
            Map.entry("住宅区", RESIDENTIAL), Map.entry("未知", UNKNOWN));

    /** 高德返回的中文级别名 → 枚举；认不出的为 {@link #UNKNOWN}。 */
    public static GeoMatchLevel fromAmap(String level) {
        return level == null ? UNKNOWN : AMAP.getOrDefault(level.trim(), UNKNOWN);
    }

    /** 是否精确到了比区县更细的位置（道路、POI、门牌等）。 */
    public boolean finerThanDistrict() {
        return this != COUNTRY && this != PROVINCE && this != CITY && this != DISTRICT && this != UNKNOWN;
    }
}
