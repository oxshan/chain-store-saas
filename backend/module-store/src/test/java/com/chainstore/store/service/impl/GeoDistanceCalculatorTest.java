package com.chainstore.store.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class GeoDistanceCalculatorTest {

    @Test
    void returnsNullWhenAnyCoordinateMissing() {
        BigDecimal lat = new BigDecimal("31.2288");
        BigDecimal lng = new BigDecimal("121.4521");
        assertThat(GeoDistanceCalculator.distanceMeters(null, lng, lat, lng)).isNull();
        assertThat(GeoDistanceCalculator.distanceMeters(lat, null, lat, lng)).isNull();
        assertThat(GeoDistanceCalculator.distanceMeters(lat, lng, null, lng)).isNull();
        assertThat(GeoDistanceCalculator.distanceMeters(lat, lng, lat, null)).isNull();
    }

    @Test
    void computesReasonableHaversineDistanceInMeters() {
        // Same point -> 0m
        BigDecimal lat1 = new BigDecimal("31.2236000");
        BigDecimal lng1 = new BigDecimal("121.4453000");
        assertThat(GeoDistanceCalculator.distanceMeters(lat1, lng1, lat1, lng1)).isEqualTo(0);

        // Jing'an Temple -> Xintiandi (~2.8-3.2 km)
        BigDecimal lat2 = new BigDecimal("31.2198000");
        BigDecimal lng2 = new BigDecimal("121.4748000");
        Integer meters = GeoDistanceCalculator.distanceMeters(lat1, lng1, lat2, lng2);
        assertThat(meters).isBetween(2500, 3500);
    }
}
