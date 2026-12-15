package com.chainstore.mock.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 真实 MySQL（Testcontainers）上跑 4 个高德接口、调用记录和测试 POI 管理。 */
@SpringBootTest(properties = {
    "mock-map.key=" + MapApplicationTest.KEY,
    "mock-map.ip-mappings=114.247.50.0/24=110000, 1.2.3.4=330100"
})
@AutoConfigureMockMvc
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class MapApplicationTest {

    static final String KEY = "test-amap-key-0123456789";

    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("mock_map")
            .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci");

    static {
        MYSQL.start();
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;

    @BeforeEach
    void cleanUp() {
        jdbc.sql("DELETE FROM call_log").update();
        jdbc.sql("DELETE FROM test_poi WHERE name LIKE '测试新增%'").update();
    }

    private ResultActions call(String path, String... params) throws Exception {
        MockHttpServletRequestBuilder request = get(path).param("key", KEY);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(request).andExpect(status().isOk());
    }

    private String center(String adcode) {
        return jdbc.sql("SELECT CONCAT(TRIM(TRAILING '.' FROM TRIM(TRAILING '0' FROM lng)), ',', TRIM(TRAILING '.' FROM TRIM(TRAILING '0' FROM lat))) "
                + "FROM region_center WHERE adcode = ?").param(adcode).query(String.class).single();
    }

    private static void expectOk(ResultActions result) throws Exception {
        result.andExpect(jsonPath("$.status").value("1")).andExpect(jsonPath("$.info").value("OK"))
                .andExpect(jsonPath("$.infocode").value("10000"));
    }

    private static void expectError(ResultActions result, String info, String infocode) throws Exception {
        result.andExpect(jsonPath("$.status").value("0")).andExpect(jsonPath("$.info").value(info))
                .andExpect(jsonPath("$.infocode").value(infocode));
    }

    // ---------------------------------------------------------------- 通用

    @Test
    void healthCheckIsUp() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void wrongOrMissingKeyIsRejectedOnEveryApi() throws Exception {
        for (String path : new String[] {"/v3/geocode/geo", "/v3/geocode/regeo", "/v3/ip", "/v3/assistant/inputtips"}) {
            expectError(mvc.perform(get(path).param("key", "wrong").param("address", "上海市")).andExpect(status().isOk()),
                    "INVALID_USER_KEY", "10001");
            expectError(mvc.perform(get(path).param("address", "上海市")).andExpect(status().isOk()), "INVALID_USER_KEY", "10001");
        }
    }

    @Test
    void unknownPathReturnsServiceNotAvailable() throws Exception {
        expectError(call("/v3/place/text", "keywords", "静安寺"), "SERVICE_NOT_AVAILABLE", "10002");
    }

    // ---------------------------------------------------------------- 地理编码

    @Test
    void geocodeDistrictReturnsDistrictCenterEveryTime() throws Exception {
        String expected = center("310106");
        for (int i = 0; i < 3; i++) {
            ResultActions result = call("/v3/geocode/geo", "address", "上海市静安区");
            expectOk(result);
            result.andExpect(jsonPath("$.count").value("1"))
                    .andExpect(jsonPath("$.geocodes[0].formatted_address").value("上海市静安区"))
                    .andExpect(jsonPath("$.geocodes[0].country").value("中国"))
                    .andExpect(jsonPath("$.geocodes[0].province").value("上海市"))
                    .andExpect(jsonPath("$.geocodes[0].city").value("上海市"))
                    .andExpect(jsonPath("$.geocodes[0].district").value("静安区"))
                    .andExpect(jsonPath("$.geocodes[0].adcode").value("310106"))
                    .andExpect(jsonPath("$.geocodes[0].location").value(expected))
                    .andExpect(jsonPath("$.geocodes[0].level").value("区县"))
                    // 没有值的字段和高德一样是空数组
                    .andExpect(jsonPath("$.geocodes[0].street").isArray())
                    .andExpect(jsonPath("$.geocodes[0].number").isArray())
                    .andExpect(jsonPath("$.geocodes[0].citycode").isArray())
                    .andExpect(jsonPath("$.geocodes[0].neighborhood.name").isArray());
        }
    }

    @Test
    void geocodeStopsAtTheLevelItRecognizes() throws Exception {
        call("/v3/geocode/geo", "address", "上海市")
                .andExpect(jsonPath("$.geocodes[0].level").value("省"))
                .andExpect(jsonPath("$.geocodes[0].adcode").value("310000"))
                .andExpect(jsonPath("$.geocodes[0].city").value("上海市"))
                .andExpect(jsonPath("$.geocodes[0].district").isArray())
                .andExpect(jsonPath("$.geocodes[0].location").value(center("310000")));
        call("/v3/geocode/geo", "address", "浙江省杭州市某某小区")
                .andExpect(jsonPath("$.geocodes[0].level").value("市"))
                .andExpect(jsonPath("$.geocodes[0].province").value("浙江省"))
                .andExpect(jsonPath("$.geocodes[0].city").value("杭州市"))
                .andExpect(jsonPath("$.geocodes[0].district").isArray())
                .andExpect(jsonPath("$.geocodes[0].adcode").value("330100"))
                .andExpect(jsonPath("$.geocodes[0].location").value(center("330100")));
        // 区县级，后面的街道门牌认不出来：仍然返回区县中心点，level 如实标为区县
        call("/v3/geocode/geo", "address", "浙江省杭州市西湖区文三路100号")
                .andExpect(jsonPath("$.geocodes[0].level").value("区县"))
                .andExpect(jsonPath("$.geocodes[0].formatted_address").value("浙江省杭州市西湖区"))
                .andExpect(jsonPath("$.geocodes[0].adcode").value("330106"))
                .andExpect(jsonPath("$.geocodes[0].location").value(center("330106")));
        // 简称 + 不设区的市
        call("/v3/geocode/geo", "address", "广东东莞市南城")
                .andExpect(jsonPath("$.geocodes[0].level").value("市"))
                .andExpect(jsonPath("$.geocodes[0].adcode").value("441900"))
                .andExpect(jsonPath("$.geocodes[0].city").value("东莞市"))
                .andExpect(jsonPath("$.geocodes[0].district").isArray());
        // 省直辖县级市
        call("/v3/geocode/geo", "address", "河南省济源市")
                .andExpect(jsonPath("$.geocodes[0].level").value("区县"))
                .andExpect(jsonPath("$.geocodes[0].adcode").value("419001"))
                .andExpect(jsonPath("$.geocodes[0].city").value("济源市"))
                .andExpect(jsonPath("$.geocodes[0].formatted_address").value("河南省济源市"));
    }

    @Test
    void geocodeUsesCityToPickBetweenSameNamedDistricts() throws Exception {
        call("/v3/geocode/geo", "address", "朝阳区")
                .andExpect(jsonPath("$.geocodes[0].adcode").value("110105"));
        call("/v3/geocode/geo", "address", "朝阳区", "city", "长春")
                .andExpect(jsonPath("$.geocodes[0].adcode").value("220104"))
                .andExpect(jsonPath("$.geocodes[0].formatted_address").value("吉林省长春市朝阳区"));
        call("/v3/geocode/geo", "address", "朝阳区", "city", "changchun")
                .andExpect(jsonPath("$.geocodes[0].adcode").value("220104"));
        call("/v3/geocode/geo", "address", "朝阳区", "city", "220100")
                .andExpect(jsonPath("$.geocodes[0].adcode").value("220104"));
    }

    @Test
    void geocodeMatchesTestPoiByHouseNumberOrName() throws Exception {
        call("/v3/geocode/geo", "address", "上海市静安区南京西路1618号")
                .andExpect(jsonPath("$.geocodes[0].level").value("门牌号"))
                .andExpect(jsonPath("$.geocodes[0].formatted_address").value("上海市静安区南京西路1618号"))
                .andExpect(jsonPath("$.geocodes[0].street").value("南京西路"))
                .andExpect(jsonPath("$.geocodes[0].number").value("1618号"))
                .andExpect(jsonPath("$.geocodes[0].adcode").value("310106"))
                .andExpect(jsonPath("$.geocodes[0].location").value("121.444726,31.224391"));
        call("/v3/geocode/geo", "address", "静安寺", "city", "上海")
                .andExpect(jsonPath("$.geocodes[0].level").value("兴趣点"))
                .andExpect(jsonPath("$.geocodes[0].formatted_address").value("上海市静安区静安寺"))
                .andExpect(jsonPath("$.geocodes[0].location").value("121.445341,31.22345"));
        // 门牌地址只写了一半的省市区也行；"南京西路"不会被当成南京市
        call("/v3/geocode/geo", "address", "南京西路1618号")
                .andExpect(jsonPath("$.geocodes[0].level").value("门牌号"))
                .andExpect(jsonPath("$.geocodes[0].adcode").value("310106"));
        // 识别出的区划和 POI 不一致时不用 POI
        call("/v3/geocode/geo", "address", "北京市南京西路1618号")
                .andExpect(jsonPath("$.geocodes[0].level").value("省"))
                .andExpect(jsonPath("$.geocodes[0].adcode").value("110000"));
    }

    @Test
    void geocodeUnknownAddressReturnsNoResultAndMissingAddressIsRejected() throws Exception {
        ResultActions result = call("/v3/geocode/geo", "address", "火星基地一号");
        expectOk(result);
        result.andExpect(jsonPath("$.count").value("0")).andExpect(jsonPath("$.geocodes.length()").value(0));
        call("/v3/geocode/geo", "address", "北京路100号").andExpect(jsonPath("$.count").value("0"));

        expectError(call("/v3/geocode/geo"), "MISSING_REQUIRED_PARAMS", "20001");
        expectError(call("/v3/geocode/geo", "address", "  "), "MISSING_REQUIRED_PARAMS", "20001");
    }

    // ---------------------------------------------------------------- 逆地理编码

    @Test
    void reverseGeocodeLandsInTheNearestDistrict() throws Exception {
        // 杭州西湖区中心点往东北偏 1 公里左右
        String[] parts = center("330106").split(",");
        String location = String.format("%.6f,%.6f", Double.parseDouble(parts[0]) + 0.008, Double.parseDouble(parts[1]) + 0.005);
        ResultActions result = call("/v3/geocode/regeo", "location", location);
        expectOk(result);
        result.andExpect(jsonPath("$.regeocode.formatted_address").value("浙江省杭州市西湖区"))
                .andExpect(jsonPath("$.regeocode.addressComponent.country").value("中国"))
                .andExpect(jsonPath("$.regeocode.addressComponent.province").value("浙江省"))
                .andExpect(jsonPath("$.regeocode.addressComponent.city").value("杭州市"))
                .andExpect(jsonPath("$.regeocode.addressComponent.district").value("西湖区"))
                .andExpect(jsonPath("$.regeocode.addressComponent.adcode").value("330106"))
                .andExpect(jsonPath("$.regeocode.addressComponent.township").isArray())
                // extensions=base 不返回 pois
                .andExpect(jsonPath("$.regeocode.pois").doesNotExist());
    }

    @Test
    void reverseGeocodeEveryDistrictCenterLandsInThatDistrict() throws Exception {
        for (String adcode : new String[] {"110101", "310115", "440106", "510104", "650102", "460202"}) {
            call("/v3/geocode/regeo", "location", center(adcode))
                    .andExpect(jsonPath("$.regeocode.addressComponent.adcode").value(adcode));
        }
    }

    @Test
    void reverseGeocodeMunicipalityHasEmptyCityAndUsesNearbyTestPoi() throws Exception {
        call("/v3/geocode/regeo", "location", "121.445341,31.22345", "extensions", "all", "radius", "300")
                .andExpect(jsonPath("$.regeocode.formatted_address").value("上海市静安区静安寺"))
                .andExpect(jsonPath("$.regeocode.addressComponent.province").value("上海市"))
                .andExpect(jsonPath("$.regeocode.addressComponent.city").isArray())
                .andExpect(jsonPath("$.regeocode.addressComponent.city.length()").value(0))
                .andExpect(jsonPath("$.regeocode.addressComponent.district").value("静安区"))
                .andExpect(jsonPath("$.regeocode.addressComponent.building.name").value("静安寺"))
                .andExpect(jsonPath("$.regeocode.addressComponent.streetNumber.street").value("南京西路"))
                .andExpect(jsonPath("$.regeocode.addressComponent.streetNumber.number").value("1686号"))
                .andExpect(jsonPath("$.regeocode.pois[0].name").value("静安寺"))
                .andExpect(jsonPath("$.regeocode.pois[0].distance").value("0.0000"))
                .andExpect(jsonPath("$.regeocode.pois[0].id").value(org.hamcrest.Matchers.startsWith("MOCK")))
                .andExpect(jsonPath("$.regeocode.pois[1].name").value("静安寺(地铁站)"))
                .andExpect(jsonPath("$.regeocode.roads").isArray())
                .andExpect(jsonPath("$.regeocode.aois").isArray());
        // 按 poitype 过滤：只要地铁站
        call("/v3/geocode/regeo", "location", "121.445341,31.22345", "extensions", "all", "poitype", "150500")
                .andExpect(jsonPath("$.regeocode.pois.length()").value(1))
                .andExpect(jsonPath("$.regeocode.pois[0].name").value("静安寺(地铁站)"));
    }

    @Test
    void reverseGeocodeValidatesParameters() throws Exception {
        expectError(call("/v3/geocode/regeo"), "MISSING_REQUIRED_PARAMS", "20001");
        expectError(call("/v3/geocode/regeo", "location", "121.4"), "INVALID_PARAMS", "20000");
        expectError(call("/v3/geocode/regeo", "location", "abc,def"), "INVALID_PARAMS", "20000");
        expectError(call("/v3/geocode/regeo", "location", "121.4,31.2", "extensions", "more"), "INVALID_PARAMS", "20000");
        expectError(call("/v3/geocode/regeo", "location", "121.4,31.2", "radius", "3001"), "INVALID_PARAMS", "20000");
        // 海外坐标（巴黎）
        expectError(call("/v3/geocode/regeo", "location", "2.3522,48.8566"), "INSUFFICIENT_ABROAD_PRIVILEGES", "20011");
    }

    // ---------------------------------------------------------------- IP 定位

    @Test
    void ipLocatesLanMappedAndDefaultCities() throws Exception {
        ResultActions lan = call("/v3/ip", "ip", "192.168.1.10");
        expectOk(lan);
        lan.andExpect(jsonPath("$.province").value("局域网"))
                .andExpect(jsonPath("$.city").isArray())
                .andExpect(jsonPath("$.adcode").isArray())
                .andExpect(jsonPath("$.rectangle").isArray());
        // 不传 ip：取请求来源（MockMvc 是 127.0.0.1）
        call("/v3/ip").andExpect(jsonPath("$.province").value("局域网"));

        call("/v3/ip", "ip", "114.247.50.2")
                .andExpect(jsonPath("$.province").value("北京市"))
                .andExpect(jsonPath("$.city").value("北京市"))
                .andExpect(jsonPath("$.adcode").value("110000"))
                .andExpect(jsonPath("$.rectangle").value(containsString(";")));
        call("/v3/ip", "ip", "1.2.3.4")
                .andExpect(jsonPath("$.province").value("浙江省"))
                .andExpect(jsonPath("$.city").value("杭州市"))
                .andExpect(jsonPath("$.adcode").value("330100"));
        call("/v3/ip", "ip", "8.8.8.8")
                .andExpect(jsonPath("$.province").value("上海市"))
                .andExpect(jsonPath("$.city").value("上海市"))
                .andExpect(jsonPath("$.adcode").value("310000"));
        // 不传 ip 时取请求来源的公网 IP
        mvc.perform(get("/v3/ip").param("key", KEY).with(r -> {
            r.setRemoteAddr("114.247.50.99");
            return r;
        })).andExpect(jsonPath("$.adcode").value("110000"));
    }

    @Test
    void illegalIpReturnsEmptyFields() throws Exception {
        for (String ip : new String[] {"abc", "300.1.1.1", "2001:db8::1"}) {
            ResultActions result = call("/v3/ip", "ip", ip);
            expectOk(result);
            result.andExpect(jsonPath("$.province").isArray()).andExpect(jsonPath("$.province.length()").value(0))
                    .andExpect(jsonPath("$.adcode").isArray());
        }
    }

    // ---------------------------------------------------------------- 输入提示

    @Test
    void inputTipsReturnRegionsAndTestPois() throws Exception {
        ResultActions result = call("/v3/assistant/inputtips", "keywords", "静安", "city", "310000");
        expectOk(result);
        result.andExpect(jsonPath("$.tips[0].name").value("静安区"))
                .andExpect(jsonPath("$.tips[0].district").value("上海市静安区"))
                .andExpect(jsonPath("$.tips[0].adcode").value("310106"))
                .andExpect(jsonPath("$.tips[0].id").isArray())
                .andExpect(jsonPath("$.tips[0].location").isArray())
                .andExpect(jsonPath("$.tips[1].name").value("静安寺"))
                .andExpect(jsonPath("$.tips[1].district").value("上海市静安区"))
                .andExpect(jsonPath("$.tips[1].location").value("121.445341,31.22345"))
                .andExpect(jsonPath("$.tips[1].address").value("南京西路1686号"));

        // 按 location 排序：离新天地最近的示例门店在前
        call("/v3/assistant/inputtips", "keywords", "链店示例", "city", "310000", "location", "121.4742,31.2190")
                .andExpect(jsonPath("$.count").value("4"))
                .andExpect(jsonPath("$.tips[0].name").value("链店示例·新天地店"));

        // citylimit：只要北京的
        call("/v3/assistant/inputtips", "keywords", "中心", "city", "110000", "citylimit", "true")
                .andExpect(jsonPath("$.count").value("1"))
                .andExpect(jsonPath("$.tips[0].name").value("方恒国际中心"))
                .andExpect(jsonPath("$.tips[0].district").value("北京市朝阳区"));

        // 只要公交数据：模拟服务没有
        call("/v3/assistant/inputtips", "keywords", "静安", "datatype", "bus").andExpect(jsonPath("$.count").value("0"));
    }

    @Test
    void inputTipsValidatesParameters() throws Exception {
        expectError(call("/v3/assistant/inputtips"), "MISSING_REQUIRED_PARAMS", "20001");
        expectError(call("/v3/assistant/inputtips", "keywords", "静安", "location", "x"), "INVALID_PARAMS", "20000");
    }

    // ---------------------------------------------------------------- 调用记录与网页

    @Test
    void callsAreLoggedWithKeyMasked() throws Exception {
        call("/v3/geocode/geo", "address", "上海市静安区");
        mvc.perform(get("/v3/ip").param("key", "wrong-key").param("ip", "8.8.8.8"));

        JsonNode calls = json.readTree(mvc.perform(get("/api/calls")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(calls.size()).isEqualTo(2);
        JsonNode ip = calls.get(0);
        assertThat(ip.get("api").asString()).isEqualTo("ip");
        assertThat(ip.get("status").asString()).isEqualTo("0");
        assertThat(ip.get("infocode").asString()).isEqualTo("10001");
        assertThat(ip.get("requestQuery").asString()).contains("key=wron****").doesNotContain("wrong-key").contains("ip=8.8.8.8");
        JsonNode geo = calls.get(1);
        assertThat(geo.get("api").asString()).isEqualTo("geo");
        assertThat(geo.get("status").asString()).isEqualTo("1");
        assertThat(geo.get("requestQuery").asString()).contains("address=上海市静安区").doesNotContain(KEY);
        assertThat(geo.get("responseBody").asString()).contains("\"adcode\":\"310106\"");
        assertThat(geo.get("durationMs").asInt()).isGreaterThanOrEqualTo(0);

        mvc.perform(get("/api/calls").param("api", "geo")).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void testPoisCanBeManagedAndAreUsedImmediately() throws Exception {
        String body = """
                {"name":"测试新增·示例门店","type":"购物服务;便民商店/便利店;便民商店/便利店","typecode":"060200",
                 "adcode":"330106","address":"文三路100号","lng":120.130000,"lat":30.280000,"tel":""}""";
        JsonNode created = json.readTree(mvc.perform(post("/api/pois").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.district").value("浙江省杭州市西湖区"))
                .andReturn().getResponse().getContentAsString());
        long id = created.get("id").asLong();

        call("/v3/geocode/geo", "address", "杭州市西湖区文三路100号")
                .andExpect(jsonPath("$.geocodes[0].level").value("门牌号"))
                .andExpect(jsonPath("$.geocodes[0].location").value("120.13,30.28"));

        mvc.perform(put("/api/pois/" + id).contentType(MediaType.APPLICATION_JSON).content(body.replace("120.130000", "120.140000")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lng").value(120.14));
        call("/v3/geocode/geo", "address", "杭州市西湖区文三路100号")
                .andExpect(jsonPath("$.geocodes[0].location").value("120.14,30.28"));

        mvc.perform(delete("/api/pois/" + id)).andExpect(status().isNoContent());
        call("/v3/geocode/geo", "address", "杭州市西湖区文三路100号").andExpect(jsonPath("$.geocodes[0].level").value("区县"));
        mvc.perform(delete("/api/pois/" + id)).andExpect(status().isNotFound());
        mvc.perform(put("/api/pois/" + id).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
    }

    @Test
    void invalidTestPoiIsRejected() throws Exception {
        mvc.perform(post("/api/pois").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"type\":\"x\",\"typecode\":\"12\",\"adcode\":\"330106\",\"address\":\"a\",\"lng\":200,\"lat\":30}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("名称不能为空")))
                .andExpect(jsonPath("$.message").value(containsString("分类码是 6 位数字")))
                .andExpect(jsonPath("$.message").value(containsString("经度超出范围")));
        // 区县编码必须存在且是区县（或不设区的市）
        mvc.perform(post("/api/pois").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"测试新增\",\"type\":\"x\",\"typecode\":\"060200\",\"adcode\":\"330100\",\"address\":\"a\",\"lng\":120,\"lat\":30}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("区县编码不存在：330100"));
    }

    @Test
    void consolePageIsServedAndEscapesContent() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("index.html"));
        String page = mvc.perform(get("/index.html")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(page).contains("地图模拟服务").contains("const esc = ")
                // 页面里的数据都经过 esc 再拼进 HTML
                .doesNotContain("innerHTML = r.");
    }
}
