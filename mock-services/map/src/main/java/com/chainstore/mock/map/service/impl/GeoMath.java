package com.chainstore.mock.map.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 球面距离与方位。坐标都是高德 GCJ-02，按球面计算即可。 */
final class GeoMath {

    /** 地球平均半径（米）。 */
    static final double EARTH_RADIUS_METERS = 6_371_008.8;
    private static final String[] DIRECTIONS = {"北", "东北", "东", "东南", "南", "西南", "西", "西北"};

    private GeoMath() {
    }

    /** Haversine 距离（米）。 */
    static double meters(double lng1, double lat1, double lng2, double lat2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /** 从点 1 看点 2 的方位（八方向）。 */
    static String direction(double lng1, double lat1, double lng2, double lat2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double dLng = Math.toRadians(lng2 - lng1);
        double y = Math.sin(dLng) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2) - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLng);
        double bearing = (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
        return DIRECTIONS[(int) Math.round(bearing / 45) % 8];
    }

    /** 高德格式的坐标 "经度,纬度"（去掉末尾多余的 0）。 */
    static String location(BigDecimal lng, BigDecimal lat) {
        return plain(lng) + "," + plain(lat);
    }

    static String location(double lng, double lat) {
        return location(BigDecimal.valueOf(lng).setScale(6, RoundingMode.HALF_UP), BigDecimal.valueOf(lat).setScale(6, RoundingMode.HALF_UP));
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    /**
     * 解析 "经度,纬度"。格式不对或超出范围返回 null。
     *
     * @return {lng, lat}
     */
    static double[] parseLocation(String text) {
        if (text == null) {
            return null;
        }
        String[] parts = text.trim().split(",");
        if (parts.length != 2) {
            return null;
        }
        try {
            double lng = Double.parseDouble(parts[0].trim());
            double lat = Double.parseDouble(parts[1].trim());
            if (Double.isNaN(lng) || Double.isNaN(lat) || lng < -180 || lng > 180 || lat < -90 || lat > 90) {
                return null;
            }
            return new double[] {lng, lat};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
