package com.chainstore.common.geo.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.chainstore.common.geo.dto.GeoPoint;
import org.junit.jupiter.api.Test;

class GeoDistanceTest {

    @Test
    void knownDistancesAreWithinOnePercent() {
        // 北京天安门 → 上海人民广场：约 1067 公里（椭球面大地线距离）
        GeoPoint tiananmen = GeoPoint.of(116.397128, 39.916527);
        GeoPoint peoplesSquare = GeoPoint.of(121.475190, 31.228833);
        assertThat(GeoDistance.meters(tiananmen, peoplesSquare)).isCloseTo(1_067_000, within(10_670.0));
        // 广州塔 → 深圳市民中心：约 98 公里
        assertThat(GeoDistance.meters(113.324520, 23.106414, 114.059560, 22.543099)).isCloseTo(98_300, within(983.0));
        // 赤道上经度差 1 度 = 111.195 公里；经线上纬度差 1 度约 111.2 公里
        assertThat(GeoDistance.meters(0, 0, 1, 0)).isCloseTo(111_195, within(1_112.0));
        assertThat(GeoDistance.meters(121, 30, 121, 31)).isCloseTo(110_900, within(1_109.0));
        // 门店尺度：上海静安寺 → 新天地 约 3 公里
        assertThat(GeoDistance.meters(121.445341, 31.22345, 121.474190, 31.219050)).isCloseTo(2_780, within(28.0));
    }

    @Test
    void edgeCases() {
        GeoPoint p = GeoPoint.of(121.4737, 31.2304);
        assertThat(GeoDistance.meters(p, p)).isZero();
        // 对称
        GeoPoint q = GeoPoint.of(116.4074, 39.9042);
        assertThat(GeoDistance.meters(p, q)).isEqualTo(GeoDistance.meters(q, p));
        // 对跖点：半个周长
        assertThat(GeoDistance.meters(0, 0, 180, 0)).isCloseTo(Math.PI * GeoDistance.EARTH_RADIUS_METERS, within(1.0));
        // 跨 180 度经线
        assertThat(GeoDistance.meters(179.5, 0, -179.5, 0)).isCloseTo(111_195, within(1_112.0));
    }
}
