package com.chainstore.store.service.impl;

import java.math.BigDecimal;

/** Haversine 球面距离计算（单位：米）。 */
public final class GeoDistanceCalculator {

    private static final double EARTH_RADIUS_METERS = 6_371_000.0;

    private GeoDistanceCalculator() {
    }

    /**
     * 计算两点之间的球面距离（四舍五入到整数米）。任一坐标为空返回 null。
     */
    public static Integer distanceMeters(BigDecimal lat1, BigDecimal lng1, BigDecimal lat2, BigDecimal lng2) {
        if (lat1 == null || lng1 == null || lat2 == null || lng2 == null) {
            return null;
        }
        double rLat1 = Math.toRadians(lat1.doubleValue());
        double rLat2 = Math.toRadians(lat2.doubleValue());
        double dLat = rLat2 - rLat1;
        double dLng = Math.toRadians(lng2.doubleValue() - lng1.doubleValue());

        double sinLat = Math.sin(dLat / 2.0);
        double sinLng = Math.sin(dLng / 2.0);
        double a = sinLat * sinLat + Math.cos(rLat1) * Math.cos(rLat2) * sinLng * sinLng;
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
        return (int) Math.round(EARTH_RADIUS_METERS * c);
    }
}
