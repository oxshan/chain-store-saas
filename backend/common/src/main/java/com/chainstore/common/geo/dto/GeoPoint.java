package com.chainstore.common.geo.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 经纬度（GCJ-02），精度与 {@code DECIMAL(10,7)} 一致。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class GeoPoint {

    /** 经度 */
    private BigDecimal lng;
    /** 纬度 */
    private BigDecimal lat;

    public static GeoPoint of(double lng, double lat) {
        return new GeoPoint(BigDecimal.valueOf(lng).setScale(7, RoundingMode.HALF_UP),
                BigDecimal.valueOf(lat).setScale(7, RoundingMode.HALF_UP));
    }

    /**
     * 解析高德格式的 "经度,纬度"。
     *
     * @return 格式不对时为 null
     */
    public static GeoPoint parse(String text) {
        if (text == null) {
            return null;
        }
        String[] parts = text.split(",");
        if (parts.length != 2) {
            return null;
        }
        try {
            return new GeoPoint(new BigDecimal(parts[0].trim()).setScale(7, RoundingMode.HALF_UP),
                    new BigDecimal(parts[1].trim()).setScale(7, RoundingMode.HALF_UP));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
