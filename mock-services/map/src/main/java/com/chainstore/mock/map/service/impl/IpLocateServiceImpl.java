package com.chainstore.mock.map.service.impl;

import com.chainstore.mock.map.bo.RegionPathBO;
import com.chainstore.mock.map.config.MapProperties;
import com.chainstore.mock.map.dto.IpReqDTO;
import com.chainstore.mock.map.dto.IpRspDTO;
import com.chainstore.mock.map.enums.AmapInfo;
import com.chainstore.mock.map.model.RegionCenter;
import com.chainstore.mock.map.service.IpLocateService;
import com.chainstore.mock.map.service.RegionService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * IP 定位：局域网 IP（10/8、172.16/12、192.168/16、127/8 等）返回 province=局域网；非法 IP、IPv6 返回空；
 * 其他 IP 按配置的映射定位，没命中定位到默认城市（默认上海）。rectangle 是城市中心点上下左右约 20~30 公里的近似矩形。
 */
@Service
public class IpLocateServiceImpl implements IpLocateService {

    private static final Logger log = LoggerFactory.getLogger(IpLocateServiceImpl.class);
    private static final BigDecimal HALF_WIDTH = new BigDecimal("0.25");
    private static final BigDecimal HALF_HEIGHT = new BigDecimal("0.2");

    private record Mapping(long network, long mask, String adcode) {
    }

    private final RegionService regions;
    private final String defaultAdcode;
    private final List<Mapping> mappings;

    public IpLocateServiceImpl(RegionService regions, MapProperties properties) {
        this.regions = regions;
        this.defaultAdcode = properties.defaultIpAdcode();
        this.mappings = parseMappings(properties.ipMappings());
    }

    @Override
    public IpRspDTO locate(IpReqDTO req, String remoteAddr) {
        String ip = AmapValues.isBlank(req.getIp()) ? remoteAddr : req.getIp().trim();
        Long value = parseIpv4(ip);
        IpRspDTO rsp = new IpRspDTO();
        rsp.setStatus(AmapValues.STATUS_OK);
        rsp.setInfo(AmapValues.INFO_OK);
        rsp.setInfocode(AmapInfo.OK.infocode());
        rsp.setProvince(List.of());
        rsp.setCity(List.of());
        rsp.setAdcode(List.of());
        rsp.setRectangle(List.of());
        if (value == null) {
            return rsp;
        }
        if (isLan(value)) {
            rsp.setProvince("局域网");
            return rsp;
        }
        String adcode = mappings.stream().filter(m -> (value & m.mask()) == m.network()).map(Mapping::adcode).findFirst()
                .orElse(defaultAdcode);
        Optional<RegionCenter> region = regions.find(adcode);
        if (region.isEmpty()) {
            log.warn("IP 定位映射的 adcode {} 不存在，按国外 IP 处理", adcode);
            return rsp;
        }
        RegionPathBO path = regions.path(region.get());
        RegionCenter center = region.get();
        rsp.setProvince(path.getProvince().getName());
        rsp.setCity(AmapValues.orEmpty(path.geocodeCityName()));
        rsp.setAdcode(center.getAdcode());
        rsp.setRectangle(rectangle(center));
        return rsp;
    }

    private static String rectangle(RegionCenter center) {
        BigDecimal lng = center.getLng();
        BigDecimal lat = center.getLat();
        return GeoMath.location(lng.subtract(HALF_WIDTH), lat.subtract(HALF_HEIGHT)) + ";"
                + GeoMath.location(lng.add(HALF_WIDTH), lat.add(HALF_HEIGHT));
    }

    static boolean isLan(long ip) {
        return inRange(ip, "10.0.0.0", 8) || inRange(ip, "172.16.0.0", 12) || inRange(ip, "192.168.0.0", 16)
                || inRange(ip, "127.0.0.0", 8) || inRange(ip, "169.254.0.0", 16) || inRange(ip, "100.64.0.0", 10)
                || inRange(ip, "0.0.0.0", 8);
    }

    private static boolean inRange(long ip, String network, int bits) {
        long mask = mask(bits);
        return (ip & mask) == (parseIpv4(network) & mask);
    }

    private static long mask(int bits) {
        return bits == 0 ? 0 : (0xFFFFFFFFL << (32 - bits)) & 0xFFFFFFFFL;
    }

    /** 点分十进制 IPv4 → 无符号整数；格式不对返回 null。 */
    static Long parseIpv4(String text) {
        if (text == null || !text.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
            return null;
        }
        long value = 0;
        for (String part : text.split("\\.")) {
            int octet = Integer.parseInt(part);
            if (octet > 255) {
                return null;
            }
            value = (value << 8) | octet;
        }
        return value;
    }

    /** 解析 "IP 或 CIDR=adcode,..."；格式不对时启动失败。 */
    private static List<Mapping> parseMappings(String text) {
        List<Mapping> result = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return result;
        }
        for (String entry : text.split(",")) {
            String item = entry.trim();
            if (item.isEmpty()) {
                continue;
            }
            String[] kv = item.split("=");
            String[] cidr = kv[0].trim().split("/");
            Long network = parseIpv4(cidr[0].trim());
            int bits = 32;
            boolean ok = kv.length == 2 && kv[1].trim().matches("\\d{6}") && network != null && cidr.length <= 2;
            if (ok && cidr.length == 2) {
                ok = cidr[1].trim().matches("\\d{1,2}") && Integer.parseInt(cidr[1].trim()) <= 32;
                bits = ok ? Integer.parseInt(cidr[1].trim()) : 32;
            }
            if (!ok) {
                throw new IllegalStateException("mock-map.ip-mappings（环境变量 AMAP_MOCK_IP_MAPPINGS）格式不对：" + item
                        + "，应为 IP 或 CIDR=6 位 adcode，例如 114.247.50.0/24=110000");
            }
            long mask = mask(bits);
            result.add(new Mapping(network & mask, mask, kv[1].trim()));
        }
        return List.copyOf(result);
    }
}
