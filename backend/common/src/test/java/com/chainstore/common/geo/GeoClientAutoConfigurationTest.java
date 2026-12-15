package com.chainstore.common.geo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.autoconfigure.CommonGeoAutoConfiguration;
import com.chainstore.common.error.BizException;
import com.chainstore.common.geo.dto.GeoPoint;
import com.chainstore.common.geo.impl.AmapGeoClient;
import com.chainstore.common.geo.impl.DisabledGeoClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class GeoClientAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(CommonGeoAutoConfiguration.class));

    @Test
    void withoutKeyTheClientIsDisabledButStartupSucceeds() {
        runner.withPropertyValues("chainstore.geo.amap.base-url=http://localhost:8094", "chainstore.geo.amap.key=").run(context -> {
            assertThat(context).hasNotFailed();
            GeoClient client = context.getBean(GeoClient.class);
            assertThat(client).isInstanceOf(DisabledGeoClient.class);
            assertThat(client.enabled()).isFalse();
            for (Runnable call : new Runnable[] {
                () -> client.geocode("上海市", null),
                () -> client.reverseGeocode(GeoPoint.of(121.4, 31.2), false),
                () -> client.locateIp("1.2.3.4"),
                () -> client.inputTips("静安", null, null)}) {
                assertThatThrownBy(call::run).isInstanceOf(BizException.class)
                        .satisfies(e -> assertThat(((BizException) e).errorCode()).isEqualTo(GeoErrorCode.GEO_DISABLED))
                        .hasMessage("地图服务未启用");
            }
        });
    }

    @Test
    void withKeyTheAmapClientIsUsed() {
        runner.withPropertyValues("chainstore.geo.amap.base-url=http://localhost:8094", "chainstore.geo.amap.key=abc",
                "chainstore.geo.amap.timeout=2s").run(context -> {
                    GeoClient client = context.getBean(GeoClient.class);
                    assertThat(client).isInstanceOf(AmapGeoClient.class);
                    assertThat(client.enabled()).isTrue();
                });
    }
}
