package com.chainstore.app.geo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.geo.GeoClient;
import com.chainstore.common.geo.GeoErrorCode;
import com.chainstore.common.geo.config.GeoProperties;
import com.chainstore.common.geo.dto.GeoPoint;
import com.chainstore.common.geo.dto.GeocodeResult;
import com.chainstore.common.geo.dto.InputTip;
import com.chainstore.common.geo.dto.IpLocation;
import com.chainstore.common.geo.dto.ReverseGeocodeResult;
import com.chainstore.common.geo.enums.GeoMatchLevel;
import com.chainstore.common.geo.impl.AmapApiException;
import com.chainstore.common.geo.impl.AmapGeoClient;
import com.chainstore.common.geo.util.GeoDistance;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

/**
 * 后端的 {@link GeoClient} 对接真实的地图模拟服务（用 {@code mock-services/Dockerfile} 构建镜像并启动，开启数字签名）：
 * 4 个接口的正常结果，以及 Key 错误、签名错误、局域网 IP、地址只到区县级。
 */
@Timeout(value = 10, unit = TimeUnit.MINUTES)
class GeoMockEndToEndTest extends IntegrationTest {

    private static final String KEY = "e2e-amap-key-0123456789abcdef";
    private static final String PRIVATE_KEY = "e2e-amap-private-key-0123456789";
    private static final int MOCK_PORT = 8094;
    private static final Network NETWORK = Network.newNetwork();

    @SuppressWarnings("resource")
    private static final MySQLContainer MOCK_MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("mock_map")
            .withNetwork(NETWORK)
            .withNetworkAliases("mock-mysql")
            .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci");

    @SuppressWarnings("resource")
    private static final GenericContainer<?> MOCK = new GenericContainer<>(
            // 固定镜像名且不在退出时删除：本机重复跑测试时复用 Docker 的构建缓存
            new ImageFromDockerfile("chain-store-test/mock-map", false)
                    .withDockerfile(mockServicesDir().resolve("Dockerfile"))
                    .withBuildArg("SERVICE", "map"))
            .withNetwork(NETWORK)
            .withExposedPorts(MOCK_PORT)
            .withEnv("PORT", Integer.toString(MOCK_PORT))
            .withEnv("MYSQL_HOST", "mock-mysql")
            .withEnv("MYSQL_DATABASE", "mock_map")
            .withEnv("MYSQL_USER", MOCK_MYSQL.getUsername())
            .withEnv("MYSQL_PASSWORD", MOCK_MYSQL.getPassword())
            .withEnv("AMAP_KEY", KEY)
            .withEnv("AMAP_PRIVATE_KEY", PRIVATE_KEY)
            .withEnv("AMAP_MOCK_IP_MAPPINGS", "114.247.50.0/24=110000")
            .withEnv("TZ", "Asia/Shanghai")
            .waitingFor(Wait.forHttp("/actuator/health").forPort(MOCK_PORT).forStatusCode(200))
            .withStartupTimeout(Duration.ofMinutes(3));

    static {
        MOCK_MYSQL.start();
        MOCK.start();
    }

    @DynamicPropertySource
    static void geoProperties(DynamicPropertyRegistry registry) {
        registry.add("chainstore.geo.amap.base-url", GeoMockEndToEndTest::mockUrl);
        registry.add("chainstore.geo.amap.key", () -> KEY);
        registry.add("chainstore.geo.amap.private-key", () -> PRIVATE_KEY);
    }

    @Autowired
    GeoClient geo;

    @Test
    void appUsesTheAmapClient() {
        assertThat(geo).isInstanceOf(AmapGeoClient.class);
        assertThat(geo.enabled()).isTrue();
    }

    @Test
    void geocodeHouseNumberOfTestPoi() {
        GeocodeResult result = geo.geocode("上海市静安区南京西路1618号", null).orElseThrow();
        assertThat(result.getLevel()).isEqualTo(GeoMatchLevel.HOUSE_NUMBER);
        assertThat(result.getLevel().finerThanDistrict()).isTrue();
        assertThat(result.getLocation()).isEqualTo(GeoPoint.of(121.444726, 31.224391));
        assertThat(result.getFormattedAddress()).isEqualTo("上海市静安区南京西路1618号");
        assertThat(result.getProvinceCode()).isEqualTo("310000");
        assertThat(result.getCityCode()).isEqualTo("310100");
        assertThat(result.getDistrictCode()).isEqualTo("310106");
        assertThat(result.getCityName()).isEqualTo("上海市");
        assertThat(result.getDistrictName()).isEqualTo("静安区");
    }

    @Test
    void geocodeDistrictOnlyAddressReturnsTheSameDistrictCenterEveryTime() {
        GeocodeResult first = geo.geocode("浙江省杭州市西湖区某某路某号", null).orElseThrow();
        assertThat(first.getLevel()).isEqualTo(GeoMatchLevel.DISTRICT);
        assertThat(first.getLevel().finerThanDistrict()).isFalse();
        assertThat(first.getProvinceCode()).isEqualTo("330000");
        assertThat(first.getCityCode()).isEqualTo("330100");
        assertThat(first.getDistrictCode()).isEqualTo("330106");
        assertThat(first.getFormattedAddress()).isEqualTo("浙江省杭州市西湖区");
        for (int i = 0; i < 3; i++) {
            assertThat(geo.geocode("浙江省杭州市西湖区某某路某号", null).orElseThrow().getLocation()).isEqualTo(first.getLocation());
        }

        // 只到市 / 认不出
        GeocodeResult city = geo.geocode("广东省东莞市", null).orElseThrow();
        assertThat(city.getLevel()).isEqualTo(GeoMatchLevel.CITY);
        assertThat(city.getCityCode()).isEqualTo("441900");
        assertThat(city.getDistrictCode()).isNull();
        assertThat(geo.geocode("火星基地一号", null)).isEmpty();
    }

    @Test
    void reverseGeocodeLandsInTheRightDistrictAndRoundTrips() {
        GeocodeResult district = geo.geocode("浙江省杭州市西湖区", null).orElseThrow();
        GeoPoint nearby = GeoPoint.of(district.getLocation().getLng().doubleValue() + 0.008, district.getLocation().getLat().doubleValue() + 0.005);
        assertThat(GeoDistance.meters(district.getLocation(), nearby)).isBetween(800.0, 1200.0);

        ReverseGeocodeResult result = geo.reverseGeocode(nearby, false).orElseThrow();
        assertThat(result.getDistrictCode()).isEqualTo("330106");
        assertThat(result.getCityCode()).isEqualTo("330100");
        assertThat(result.getCityName()).isEqualTo("杭州市");
        assertThat(result.getFormattedAddress()).isEqualTo("浙江省杭州市西湖区");
        assertThat(result.getPois()).isEmpty();

        // 直辖市：高德的 city 为空，客户端补成直辖市名；附近的测试 POI
        ReverseGeocodeResult jingan = geo.reverseGeocode(GeoPoint.of(121.445341, 31.22345), true).orElseThrow();
        assertThat(jingan.getFormattedAddress()).isEqualTo("上海市静安区静安寺");
        assertThat(jingan.getCityName()).isEqualTo("上海市");
        assertThat(jingan.getCityCode()).isEqualTo("310100");
        assertThat(jingan.getDistrictCode()).isEqualTo("310106");
        assertThat(jingan.getPois()).isNotEmpty();
        assertThat(jingan.getPois().getFirst().getName()).isEqualTo("静安寺");
        assertThat(jingan.getPois().getFirst().getDistanceMeters()).isZero();
    }

    @Test
    void locateIp() {
        assertThat(geo.locateIp("192.168.1.10")).as("局域网 IP").isEmpty();
        assertThat(geo.locateIp("10.0.0.1")).as("局域网 IP").isEmpty();

        IpLocation beijing = geo.locateIp("114.247.50.2").orElseThrow();
        assertThat(beijing.getProvinceCode()).isEqualTo("110000");
        assertThat(beijing.getProvinceName()).isEqualTo("北京市");
        assertThat(beijing.getCityName()).isEqualTo("北京市");
        assertThat(beijing.getSouthWest()).isNotNull();
        assertThat(beijing.getNorthEast().getLng()).isGreaterThan(beijing.getSouthWest().getLng());

        IpLocation fallback = geo.locateIp("8.8.8.8").orElseThrow();
        assertThat(fallback.getProvinceCode()).as("没配映射的公网 IP 默认定位到上海").isEqualTo("310000");
    }

    @Test
    void inputTips() {
        List<InputTip> tips = geo.inputTips("静安", "310000", GeoPoint.of(121.4453, 31.2234));
        assertThat(tips).isNotEmpty();
        assertThat(tips.getFirst().getName()).isEqualTo("静安区");
        assertThat(tips.getFirst().getId()).isNull();
        assertThat(tips.getFirst().getLocation()).isNull();
        InputTip temple = tips.stream().filter(t -> "静安寺".equals(t.getName())).findFirst().orElseThrow();
        assertThat(temple.getId()).startsWith("MOCK");
        assertThat(temple.getDistrict()).isEqualTo("上海市静安区");
        assertThat(temple.getRegionCode()).isEqualTo("310106");
        assertThat(temple.getLocation()).isEqualTo(GeoPoint.of(121.445341, 31.22345));
        assertThat(temple.getAddress()).isEqualTo("南京西路1686号");

        assertThat(geo.inputTips("不存在的关键词xyz", null, null)).isEmpty();
    }

    @Test
    void wrongKeyAndWrongSignatureAreReportedAsUnavailable() {
        AmapGeoClient wrongKey = client("wrong-key", PRIVATE_KEY);
        assertThatThrownBy(() -> wrongKey.geocode("上海市", null)).isInstanceOf(BizException.class).satisfies(e -> {
            assertThat(((BizException) e).errorCode()).isEqualTo(GeoErrorCode.GEO_UNAVAILABLE);
            assertThat(((AmapApiException) e.getCause()).infocode()).isEqualTo("10001");
        });

        AmapGeoClient wrongSignature = client(KEY, "wrong-private-key");
        assertThatThrownBy(() -> wrongSignature.reverseGeocode(GeoPoint.of(121.4, 31.2), false)).isInstanceOf(BizException.class)
                .satisfies(e -> {
                    assertThat(((BizException) e).errorCode()).isEqualTo(GeoErrorCode.GEO_UNAVAILABLE);
                    assertThat(((AmapApiException) e.getCause()).infocode()).isEqualTo("10007");
                });

        // 模拟服务开了数字签名，不带 sig 也不行
        AmapGeoClient noSignature = client(KEY, null);
        assertThatThrownBy(() -> noSignature.locateIp("8.8.8.8")).isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((AmapApiException) e.getCause()).infocode()).isEqualTo("10007"));
    }

    @Test
    void outOfChinaCoordinateIsAnInvalidRequest() {
        assertThatThrownBy(() -> geo.reverseGeocode(GeoPoint.of(2.3522, 48.8566), false)).isInstanceOf(BizException.class)
                .satisfies(e -> {
                    assertThat(((BizException) e).errorCode()).isEqualTo(GeoErrorCode.GEO_REQUEST_INVALID);
                    assertThat(((AmapApiException) e.getCause()).infocode()).isEqualTo("20011");
                });
    }

    private static AmapGeoClient client(String key, String privateKey) {
        return new AmapGeoClient(new GeoProperties.Amap(mockUrl(), key, privateKey, Duration.ofSeconds(5)), JsonMapper.builder().build());
    }

    private static String mockUrl() {
        return "http://" + MOCK.getHost() + ":" + MOCK.getMappedPort(MOCK_PORT);
    }

    /** 测试从 backend/app 或 backend 目录运行都能找到仓库里的 mock-services。 */
    private static Path mockServicesDir() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            Path candidate = dir.resolve("mock-services");
            if (Files.isRegularFile(candidate.resolve("Dockerfile"))) {
                return candidate;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("找不到 mock-services/Dockerfile");
    }
}
