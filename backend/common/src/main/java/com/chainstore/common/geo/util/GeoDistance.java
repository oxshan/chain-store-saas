package com.chainstore.common.geo.util;

import com.chainstore.common.geo.dto.GeoPoint;

/**
 * 两点的球面距离（Haversine 公式，地球按半径 {@value #EARTH_RADIUS_METERS} 米的球体）。
 * 城市范围内与椭球面距离的误差在 0.5% 以内，够门店按距离排序用。GCJ-02 坐标可以直接算。
 */
public final class GeoDistance {

    /** 地球平均半径（米，IUGG）。 */
    public static final double EARTH_RADIUS_METERS = 6_371_008.8;

    private GeoDistance() {
    }

    /** 两点距离（米）。 */
    public static double meters(GeoPoint a, GeoPoint b) {
        return meters(a.getLng().doubleValue(), a.getLat().doubleValue(), b.getLng().doubleValue(), b.getLat().doubleValue());
    }

    /**
     * 两点距离（米）。注意参数顺序：经度在前。
     *
     * @param lng1 点 1 经度
     * @param lat1 点 1 纬度
     * @param lng2 点 2 经度
     * @param lat2 点 2 纬度
     */
    public static double meters(double lng1, double lat1, double lng2, double lat2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double dPhi = Math.toRadians(lat2 - lat1);
        double dLambda = Math.toRadians(lng2 - lng1);
        double h = Math.sin(dPhi / 2) * Math.sin(dPhi / 2)
                + Math.cos(phi1) * Math.cos(phi2) * Math.sin(dLambda / 2) * Math.sin(dLambda / 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1, Math.sqrt(h)));
    }
}
