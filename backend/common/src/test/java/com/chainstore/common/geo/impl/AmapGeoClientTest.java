package com.chainstore.common.geo.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import com.chainstore.common.geo.GeoErrorCode;
import com.chainstore.common.geo.config.GeoProperties;
import com.chainstore.common.geo.dto.GeoPoint;
import com.chainstore.common.geo.dto.GeocodeResult;
import com.chainstore.common.geo.dto.IpLocation;
import com.chainstore.common.geo.dto.ReverseGeocodeResult;
import com.chainstore.common.geo.enums.GeoMatchLevel;
import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 用本地 HTTP 服务扮演高德，验证请求参数、签名、响应解析（含"空值是 []"）和错误码转换。对接真实模拟服务的测试在 app 模块。 */
class AmapGeoClientTest {

    private static final String KEY = "test-amap-key";
    private static final String PRIVATE_KEY = "test-private-key";

    private final AtomicReference<String> path = new AtomicReference<>();
    private final AtomicReference<Map<String, String>> params = new AtomicReference<>();
    private volatile int responseStatus = 200;
    private volatile String responseBody = "{}";
    private HttpServer server;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            path.set(exchange.getRequestURI().getPath());
            Map<String, String> query = new LinkedHashMap<>();
            String raw = exchange.getRequestURI().getRawQuery();
            for (String pair : raw == null ? new String[0] : raw.split("&")) {
                String[] kv = pair.split("=", 2);
                query.put(kv[0], URLDecoder.decode(kv.length > 1 ? kv[1] : "", StandardCharsets.UTF_8));
            }
            params.set(query);
            byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
            exchange.sendResponseHeaders(responseStatus, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private AmapGeoClient client(String privateKey) {
        String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
        return new AmapGeoClient(new GeoProperties.Amap(base, KEY, privateKey, Duration.ofSeconds(3)), JsonMapper.builder().build());
    }

    @Test
    void geocodeSendsParametersAndParsesDistrictLevelResult() {
        responseBody = """
                {"status":"1","info":"OK","infocode":"10000","count":"1","geocodes":[{"formatted_address":"上海市静安区",
                "country":"中国","province":"上海市","citycode":[],"city":"上海市","district":"静安区","township":[],
                "neighborhood":{"name":[],"type":[]},"building":{"name":[],"type":[]},"adcode":"310106","street":[],"number":[],
                "location":"121.447348,31.227718","level":"区县"}]}""";
        GeocodeResult result = client(null).geocode(" 上海市静安区 & 1号 ", "上海").orElseThrow();

        assertThat(path.get()).isEqualTo("/v3/geocode/geo");
        assertThat(params.get()).containsEntry("address", "上海市静安区 & 1号").containsEntry("city", "上海")
                .containsEntry("key", KEY).doesNotContainKey("sig");
        assertThat(result.getLocation()).isEqualTo(new GeoPoint(new BigDecimal("121.4473480"), new BigDecimal("31.2277180")));
        assertThat(result.getLevel()).isEqualTo(GeoMatchLevel.DISTRICT);
        assertThat(result.getFormattedAddress()).isEqualTo("上海市静安区");
        assertThat(result.getProvinceCode()).isEqualTo("310000");
        assertThat(result.getCityCode()).isEqualTo("310100");
        assertThat(result.getDistrictCode()).isEqualTo("310106");
        assertThat(result.getProvinceName()).isEqualTo("上海市");
        assertThat(result.getCityName()).isEqualTo("上海市");
        assertThat(result.getDistrictName()).isEqualTo("静安区");
    }

    @Test
    void geocodeCityLevelAndNoResult() {
        responseBody = """
                {"status":"1","info":"OK","infocode":"10000","count":"1","geocodes":[{"formatted_address":"广东省东莞市",
                "province":"广东省","city":"东莞市","district":[],"adcode":"441900","location":"113.751884,23.021016","level":"市"}]}""";
        GeocodeResult result = client(null).geocode("广东省东莞市", null).orElseThrow();
        assertThat(params.get()).doesNotContainKey("city");
        assertThat(result.getLevel()).isEqualTo(GeoMatchLevel.CITY);
        assertThat(result.getCityCode()).isEqualTo("441900");
        assertThat(result.getDistrictCode()).isNull();
        assertThat(result.getDistrictName()).isNull();

        responseBody = "{\"status\":\"1\",\"info\":\"OK\",\"infocode\":\"10000\",\"count\":\"0\",\"geocodes\":[]}";
        assertThat(client(null).geocode("火星", null)).isEmpty();
        assertThatThrownBy(() -> client(null).geocode(" ", null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void signatureFollowsAmapRule() {
        responseBody = "{\"status\":\"1\",\"info\":\"OK\",\"infocode\":\"10000\",\"count\":\"0\",\"geocodes\":[]}";
        client(PRIVATE_KEY).geocode("上海市静安区南京西路1618号", "310000");
        Map<String, String> sent = params.get();
        // 按参数名升序拼接原文（不做 URL 编码），末尾加私钥，MD5
        String expected = md5("address=上海市静安区南京西路1618号&city=310000&key=" + KEY + PRIVATE_KEY);
        assertThat(sent.get("sig")).isEqualTo(expected);
        // 官方例子
        Map<String, String> example = new LinkedHashMap<>();
        example.put("a", "23");
        example.put("b", "12");
        example.put("d", "48");
        example.put("f", "8");
        example.put("c", "67");
        assertThat(AmapGeoClient.sign(example, "bbbbb")).isEqualTo(md5("a=23&b=12&c=67&d=48&f=8bbbbb"));
    }

    @Test
    void reverseGeocodeFillsMunicipalityCityAndPois() {
        responseBody = """
                {"status":"1","info":"OK","infocode":"10000","regeocode":{"formatted_address":"上海市静安区静安寺",
                "addressComponent":{"country":"中国","province":"上海市","city":[],"citycode":[],"district":"静安区","adcode":"310106",
                "township":[],"towncode":[]},"pois":[{"id":"MOCK000001","name":"静安寺","type":"风景名胜;风景名胜;寺庙道观","tel":[],
                "direction":"北","distance":"12.6","location":"121.445341,31.22345","address":"南京西路1686号","businessarea":[]}],
                "roads":[],"roadinters":[],"aois":[]}}""";
        ReverseGeocodeResult result = client(null).reverseGeocode(GeoPoint.of(121.4453412, 31.2234), true).orElseThrow();

        assertThat(path.get()).isEqualTo("/v3/geocode/regeo");
        // 小数点后不超过 6 位
        assertThat(params.get()).containsEntry("location", "121.445341,31.2234").containsEntry("extensions", "all");
        assertThat(result.getFormattedAddress()).isEqualTo("上海市静安区静安寺");
        assertThat(result.getCityCode()).isEqualTo("310100");
        assertThat(result.getCityName()).isEqualTo("上海市");
        assertThat(result.getDistrictCode()).isEqualTo("310106");
        assertThat(result.getPois()).hasSize(1);
        assertThat(result.getPois().getFirst().getName()).isEqualTo("静安寺");
        assertThat(result.getPois().getFirst().getDistanceMeters()).isEqualTo(13);
        assertThat(result.getPois().getFirst().getLocation()).isEqualTo(GeoPoint.of(121.445341, 31.22345));

        client(null).reverseGeocode(GeoPoint.of(121.4, 31.2), false);
        assertThat(params.get()).containsEntry("extensions", "base");
    }

    @Test
    void ipLanAndCity() {
        responseBody = "{\"status\":\"1\",\"info\":\"OK\",\"infocode\":\"10000\",\"province\":\"局域网\",\"city\":[],\"adcode\":[],\"rectangle\":[]}";
        assertThat(client(null).locateIp("192.168.1.1")).isEmpty();
        assertThat(params.get()).containsEntry("ip", "192.168.1.1");

        responseBody = """
                {"status":"1","info":"OK","infocode":"10000","province":"浙江省","city":"杭州市","adcode":"330100",
                "rectangle":"119.9,30.0;120.5,30.5"}""";
        IpLocation location = client(null).locateIp("1.2.3.4").orElseThrow();
        assertThat(location.getProvinceCode()).isEqualTo("330000");
        assertThat(location.getCityCode()).isEqualTo("330100");
        assertThat(location.getCityName()).isEqualTo("杭州市");
        assertThat(location.getSouthWest()).isEqualTo(GeoPoint.of(119.9, 30.0));
        assertThat(location.getNorthEast()).isEqualTo(GeoPoint.of(120.5, 30.5));

        client(null).locateIp(null);
        assertThat(params.get()).doesNotContainKey("ip");
    }

    @Test
    void inputTipsParseRegionAndPoiTips() {
        responseBody = """
                {"status":"1","info":"OK","infocode":"10000","count":"2","tips":[
                {"id":[],"name":"静安区","district":"上海市静安区","adcode":"310106","location":[],"address":[],"typecode":"190105","city":[]},
                {"id":"MOCK000001","name":"静安寺","district":"上海市静安区","adcode":"310106","location":"121.445341,31.22345",
                "address":"南京西路1686号","typecode":"110205","city":[]}]}""";
        var tips = client(null).inputTips("静安", "310000", GeoPoint.of(121.44, 31.22));
        assertThat(params.get()).containsEntry("keywords", "静安").containsEntry("city", "310000").containsEntry("location", "121.44,31.22");
        assertThat(tips).hasSize(2);
        assertThat(tips.get(0).getId()).isNull();
        assertThat(tips.get(0).getLocation()).isNull();
        assertThat(tips.get(0).getAddress()).isNull();
        assertThat(tips.get(1).getId()).isEqualTo("MOCK000001");
        assertThat(tips.get(1).getRegionCode()).isEqualTo("310106");
        assertThat(tips.get(1).getAddress()).isEqualTo("南京西路1686号");
    }

    @Test
    void errorsBecomeBizExceptions() {
        expectError("10001", "INVALID_USER_KEY", GeoErrorCode.GEO_UNAVAILABLE);
        expectError("10007", "INVALID_USER_SIGNATURE", GeoErrorCode.GEO_UNAVAILABLE);
        expectError("10003", "DAILY_QUERY_OVER_LIMIT", GeoErrorCode.GEO_BUSY);
        expectError("10021", "CUQPS_HAS_EXCEEDED_THE_LIMIT", GeoErrorCode.GEO_BUSY);
        expectError("20000", "INVALID_PARAMS", GeoErrorCode.GEO_REQUEST_INVALID);

        responseStatus = 502;
        responseBody = "bad gateway";
        assertThatThrownBy(() -> client(null).geocode("上海", null)).isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).errorCode()).isEqualTo(GeoErrorCode.GEO_UNAVAILABLE));
        responseStatus = 200;
        responseBody = "not json";
        assertThatThrownBy(() -> client(null).geocode("上海", null)).isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).errorCode()).isEqualTo(GeoErrorCode.GEO_UNAVAILABLE));
        // 连不上
        AmapGeoClient unreachable = new AmapGeoClient(new GeoProperties.Amap("http://127.0.0.1:1", KEY, null, Duration.ofSeconds(1)),
                JsonMapper.builder().build());
        assertThatThrownBy(() -> unreachable.geocode("上海", null)).isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).errorCode()).isEqualTo(GeoErrorCode.GEO_UNAVAILABLE));
    }

    @Test
    void missingKeyIsRejectedAtConstruction() {
        assertThatThrownBy(() -> new AmapGeoClient(new GeoProperties.Amap(null, " ", null, null), JsonMapper.builder().build()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("AMAP_KEY");
    }

    private void expectError(String infocode, String info, GeoErrorCode expected) {
        responseBody = "{\"status\":\"0\",\"info\":\"" + info + "\",\"infocode\":\"" + infocode + "\"}";
        assertThatThrownBy(() -> client(null).geocode("上海", null))
                .isInstanceOf(BizException.class)
                .satisfies(e -> {
                    BizException biz = (BizException) e;
                    assertThat(biz.errorCode()).isEqualTo(expected);
                    assertThat(biz.getCause()).isInstanceOf(AmapApiException.class);
                    assertThat(((AmapApiException) biz.getCause()).infocode()).isEqualTo(infocode);
                    // 给用户看的 msg 不带高德的内部错误
                    assertThat(biz.getMessage()).doesNotContain(info);
                });
    }

    private static String md5(String text) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("MD5")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
