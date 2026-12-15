package com.chainstore.mock.map.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class GeoMathTest {

    @Test
    void haversineDistanceIsWithinOnePercentOfKnownValues() {
        // 北京天安门 → 上海人民广场 约 1067 公里
        assertThat(GeoMath.meters(116.397128, 39.916527, 121.475190, 31.228833)).isCloseTo(1_067_000, within(10_670.0));
        // 赤道上经度差 1 度 ≈ 111.195 公里
        assertThat(GeoMath.meters(0, 0, 1, 0)).isCloseTo(111_195, within(1_112.0));
        assertThat(GeoMath.meters(121.4, 31.2, 121.4, 31.2)).isZero();
    }

    @Test
    void directionUsesEightCompassPoints() {
        assertThat(GeoMath.direction(121, 31, 121, 31.01)).isEqualTo("北");
        assertThat(GeoMath.direction(121, 31, 121.01, 31.01)).isEqualTo("东北");
        assertThat(GeoMath.direction(121, 31, 121.01, 31)).isEqualTo("东");
        assertThat(GeoMath.direction(121, 31, 120.99, 30.99)).isEqualTo("西南");
    }

    @Test
    void parsesAndFormatsLocations() {
        assertThat(GeoMath.parseLocation("121.445341, 31.22345")).containsExactly(121.445341, 31.22345);
        assertThat(GeoMath.parseLocation("121.4")).isNull();
        assertThat(GeoMath.parseLocation("200,31")).isNull();
        assertThat(GeoMath.parseLocation("a,b")).isNull();
        assertThat(GeoMath.location(new BigDecimal("121.445340"), new BigDecimal("31.000000"))).isEqualTo("121.44534,31");
    }
}
