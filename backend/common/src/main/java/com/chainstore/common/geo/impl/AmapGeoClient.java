package com.chainstore.common.geo.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.geo.GeoClient;
import com.chainstore.common.geo.GeoErrorCode;
import com.chainstore.common.geo.config.GeoProperties;
import com.chainstore.common.geo.dto.GeoPoint;
import com.chainstore.common.geo.dto.GeocodeResult;
import com.chainstore.common.geo.dto.InputTip;
import com.chainstore.common.geo.dto.IpLocation;
import com.chainstore.common.geo.dto.NearbyPoi;
import com.chainstore.common.geo.dto.ReverseGeocodeResult;
import com.chainstore.common.geo.enums.GeoMatchLevel;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 高德 Web 服务 API v3 客户端（也对接 {@code mock-services/map}）：
 * {@code /v3/geocode/geo}、{@code /v3/geocode/regeo}、{@code /v3/ip}、{@code /v3/assistant/inputtips}。
 *
 * <p>配置了私钥时按高德的数字签名规则加 {@code sig}：
 * {@code MD5(按参数名升序的 "名=值" 用 & 连接（含 key，值用原文） + 私钥)}，请求时参数值再做 URL 编码。
 *
 * <p>高德的约定：有值时是字符串，没有值时是空数组 {@code []}；出错也是 HTTP 200，看 {@code status / infocode}。
 */
public class AmapGeoClient implements GeoClient {

    private static final Logger log = LoggerFactory.getLogger(AmapGeoClient.class);
    private static final Set<String> MUNICIPALITY_PREFIXES = Set.of("11", "12", "31", "50");
    /** 限流、配额类错误 → 繁忙 */
    private static final Set<String> BUSY_CODES = Set.of(
            "10003", "10004", "10010", "10014", "10015", "10016", "10019", "10020", "10021", "10029", "10044", "10045");
    /** 参数类错误 → 地址或位置无效 */
    private static final Set<String> INVALID_REQUEST_CODES = Set.of("20000", "20001", "20011", "20012");

    private final String baseUrl;
    private final String key;
    private final String privateKey;
    private final GeoProperties.Amap config;
    private final JsonMapper json;
    private final HttpClient http;

    public AmapGeoClient(GeoProperties.Amap config, JsonMapper json) {
        if (config == null || !config.enabled()) {
            throw new IllegalStateException("chainstore.geo.amap.key（环境变量 AMAP_KEY）未配置");
        }
        String base = config.baseUrl();
        this.baseUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        this.key = config.key();
        this.privateKey = config.privateKey();
        this.config = config;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(config.timeout()).build();
    }

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public Optional<GeocodeResult> geocode(String address, String city) {
        requireText(address, "address");
        Map<String, String> params = new LinkedHashMap<>();
        params.put("address", address.trim());
        putIfPresent(params, "city", city);
        JsonNode body = get("/v3/geocode/geo", params);
        JsonNode geocodes = body.path("geocodes");
        if (!geocodes.isArray() || geocodes.isEmpty()) {
            return Optional.empty();
        }
        JsonNode item = geocodes.get(0);
        GeoPoint location = GeoPoint.parse(text(item, "location"));
        String adcode = text(item, "adcode");
        if (location == null || !isAdcode(adcode)) {
            return Optional.empty();
        }
        Codes codes = Codes.of(adcode);
        return Optional.of(GeocodeResult.builder()
                .location(location)
                .level(GeoMatchLevel.fromAmap(text(item, "level")))
                .formattedAddress(text(item, "formatted_address"))
                .provinceCode(codes.province())
                .cityCode(codes.city())
                .districtCode(codes.district())
                .provinceName(text(item, "province"))
                .cityName(text(item, "city"))
                .districtName(codes.district() == null ? null : text(item, "district"))
                .build());
    }

    @Override
    public Optional<ReverseGeocodeResult> reverseGeocode(GeoPoint point, boolean includePois) {
        if (point == null || point.getLng() == null || point.getLat() == null) {
            throw new IllegalArgumentException("point 不能为空");
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("location", format(point));
        params.put("extensions", includePois ? "all" : "base");
        JsonNode regeocode = get("/v3/geocode/regeo", params).path("regeocode");
        JsonNode component = regeocode.path("addressComponent");
        String adcode = text(component, "adcode");
        if (!isAdcode(adcode)) {
            return Optional.empty();
        }
        Codes codes = Codes.of(adcode);
        String province = text(component, "province");
        String city = text(component, "city");
        List<NearbyPoi> pois = new ArrayList<>();
        for (JsonNode poi : regeocode.path("pois")) {
            pois.add(NearbyPoi.builder()
                    .id(text(poi, "id"))
                    .name(text(poi, "name"))
                    .type(text(poi, "type"))
                    .address(text(poi, "address"))
                    .location(GeoPoint.parse(text(poi, "location")))
                    .distanceMeters(parseDistance(text(poi, "distance")))
                    .build());
        }
        return Optional.of(ReverseGeocodeResult.builder()
                .formattedAddress(text(regeocode, "formatted_address"))
                .provinceCode(codes.province())
                .cityCode(codes.city())
                .districtCode(codes.district())
                .provinceName(province)
                // 高德对直辖市返回空的 city，这里补成直辖市名
                .cityName(city != null ? city : codes.municipality() ? province : null)
                .districtName(codes.district() == null ? null : text(component, "district"))
                .pois(pois)
                .build());
    }

    @Override
    public Optional<IpLocation> locateIp(String ip) {
        Map<String, String> params = new LinkedHashMap<>();
        putIfPresent(params, "ip", ip);
        JsonNode body = get("/v3/ip", params);
        String adcode = text(body, "adcode");
        String province = text(body, "province");
        if (!isAdcode(adcode) || province == null) {
            // 局域网（province=局域网，adcode 为空）、非法 IP、国外 IP
            return Optional.empty();
        }
        Codes codes = Codes.of(adcode);
        GeoPoint southWest = null;
        GeoPoint northEast = null;
        String rectangle = text(body, "rectangle");
        if (rectangle != null && rectangle.contains(";")) {
            String[] corners = rectangle.split(";");
            southWest = GeoPoint.parse(corners[0]);
            northEast = GeoPoint.parse(corners[1]);
        }
        return Optional.of(IpLocation.builder()
                .provinceCode(codes.province())
                .cityCode(codes.city())
                .provinceName(province)
                .cityName(text(body, "city"))
                .southWest(southWest)
                .northEast(northEast)
                .build());
    }

    @Override
    public List<InputTip> inputTips(String keywords, String city, GeoPoint near) {
        requireText(keywords, "keywords");
        Map<String, String> params = new LinkedHashMap<>();
        params.put("keywords", keywords.trim());
        putIfPresent(params, "city", city);
        if (near != null) {
            params.put("location", format(near));
        }
        List<InputTip> tips = new ArrayList<>();
        for (JsonNode tip : get("/v3/assistant/inputtips", params).path("tips")) {
            tips.add(InputTip.builder()
                    .id(text(tip, "id"))
                    .name(text(tip, "name"))
                    .district(text(tip, "district"))
                    .regionCode(text(tip, "adcode"))
                    .location(GeoPoint.parse(text(tip, "location")))
                    .address(text(tip, "address"))
                    .build());
        }
        return tips;
    }

    // ---------------------------------------------------------------- 请求

    private JsonNode get(String path, Map<String, String> params) {
        Map<String, String> all = new LinkedHashMap<>(params);
        all.put("key", key);
        if (privateKey != null) {
            all.put("sig", sign(all, privateKey));
        }
        StringBuilder query = new StringBuilder();
        all.forEach((name, value) -> query.append(query.isEmpty() ? "?" : "&")
                .append(name).append('=').append(URLEncoder.encode(value, StandardCharsets.UTF_8)));
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path + query))
                .timeout(config.timeout())
                .GET()
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw BizException.withCause(GeoErrorCode.GEO_UNAVAILABLE, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw BizException.withCause(GeoErrorCode.GEO_UNAVAILABLE, e);
        }
        if (response.statusCode() != 200) {
            throw BizException.withCause(GeoErrorCode.GEO_UNAVAILABLE,
                    new IllegalStateException("地图服务 " + path + " 返回 HTTP " + response.statusCode()));
        }
        JsonNode body;
        try {
            body = json.readTree(response.body());
        } catch (JacksonException e) {
            throw BizException.withCause(GeoErrorCode.GEO_UNAVAILABLE, e);
        }
        if (!"1".equals(text(body, "status"))) {
            String infocode = text(body, "infocode");
            String info = text(body, "info");
            log.warn("地图服务 {} 返回错误：infocode={} info={}", path, infocode, info);
            GeoErrorCode code = BUSY_CODES.contains(infocode) ? GeoErrorCode.GEO_BUSY
                    : INVALID_REQUEST_CODES.contains(infocode) ? GeoErrorCode.GEO_REQUEST_INVALID
                    : GeoErrorCode.GEO_UNAVAILABLE;
            throw BizException.withCause(code, new AmapApiException(infocode, info));
        }
        return body;
    }

    /** 高德数字签名（小写十六进制）。sig 自己不参与。 */
    static String sign(Map<String, String> params, String privateKey) {
        TreeMap<String, String> sorted = new TreeMap<>(params);
        sorted.remove("sig");
        StringBuilder text = new StringBuilder();
        sorted.forEach((name, value) -> text.append(text.isEmpty() ? "" : "&").append(name).append('=').append(value));
        text.append(privateKey);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------- 解析

    /** 高德坐标 "经度,纬度"，小数点后不超过 6 位。 */
    static String format(GeoPoint point) {
        return scale(point.getLng()) + "," + scale(point.getLat());
    }

    private static String scale(BigDecimal value) {
        return value.setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    /** 字符串字段；空数组 / 缺失 / 空串为 null。 */
    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isString()) {
            return null;
        }
        String text = value.asString();
        return text.isBlank() ? null : text;
    }

    private static boolean isAdcode(String adcode) {
        return adcode != null && adcode.matches("\\d{6}");
    }

    private static Integer parseDistance(String text) {
        if (text == null) {
            return null;
        }
        try {
            return (int) Math.round(Double.parseDouble(text));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static void putIfPresent(Map<String, String> params, String name, String value) {
        if (value != null && !value.isBlank()) {
            params.put(name, value.trim());
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " 不能为空");
        }
    }

    /**
     * 由高德的 adcode 推出我们的省 / 市 / 区县编码（与 sys_region 一致）：
     * {@code XX0000} 只到省；{@code XXXX00} 到市（直辖市的市级是 XX0100）；其他到区县，市级取前 4 位（省直辖县级市的市级是 XX9000）。
     */
    private record Codes(String province, String city, String district, boolean municipality) {

        static Codes of(String adcode) {
            String code = adcode.trim();
            String province = code.substring(0, 2) + "0000";
            String city = code.endsWith("0000") ? null : code.substring(0, 4) + "00";
            String district = code.endsWith("00") ? null : code;
            return new Codes(province, city, district, MUNICIPALITY_PREFIXES.contains(code.substring(0, 2)));
        }
    }
}
