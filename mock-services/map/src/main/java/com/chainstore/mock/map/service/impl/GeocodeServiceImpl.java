package com.chainstore.mock.map.service.impl;

import com.chainstore.mock.map.bo.AddressMatchBO;
import com.chainstore.mock.map.bo.RegionPathBO;
import com.chainstore.mock.map.dto.AddressComponentRspDTO;
import com.chainstore.mock.map.dto.GeocodeItemRspDTO;
import com.chainstore.mock.map.dto.GeocodeReqDTO;
import com.chainstore.mock.map.dto.GeocodeRspDTO;
import com.chainstore.mock.map.dto.NameTypeRspDTO;
import com.chainstore.mock.map.dto.RegeoPoiRspDTO;
import com.chainstore.mock.map.dto.RegeoReqDTO;
import com.chainstore.mock.map.dto.RegeoRspDTO;
import com.chainstore.mock.map.dto.RegeocodeRspDTO;
import com.chainstore.mock.map.dto.StreetNumberRspDTO;
import com.chainstore.mock.map.enums.AmapInfo;
import com.chainstore.mock.map.mapper.TestPoiMapper;
import com.chainstore.mock.map.model.RegionCenter;
import com.chainstore.mock.map.model.TestPoi;
import com.chainstore.mock.map.service.AmapException;
import com.chainstore.mock.map.service.GeocodeService;
import com.chainstore.mock.map.service.RegionService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * 地理编码：先找测试 POI（地址里含 POI 的门牌地址 → 门牌号级；含 POI 名称 → 兴趣点级），找不到再按识别出的省 / 市 / 区县
 * 返回那一级的中心点。结果只取决于输入和数据，同一地址每次返回同一个坐标。
 *
 * <p>逆地理编码：附近 {@value #NEAR_POI_METERS} 米内有测试 POI 时按该 POI 所在区县和名称拼地址，否则落到中心点最近的区县。
 */
@Service
public class GeocodeServiceImpl implements GeocodeService {

    /** 逆地理编码时，离这么近的测试 POI 用来拼 formatted_address。 */
    static final double NEAR_POI_METERS = 200;
    private static final int MAX_RADIUS = 3000;
    private static final int DEFAULT_RADIUS = 1000;
    private static final int MAX_POIS = 20;
    private static final Pattern STREET_NUMBER = Pattern.compile("^(.+?(?:大道|路|街|道|巷|弄))(\\d+(?:-\\d+)?号)$");

    private final RegionService regions;
    private final TestPoiMapper poiMapper;

    public GeocodeServiceImpl(RegionService regions, TestPoiMapper poiMapper) {
        this.regions = regions;
        this.poiMapper = poiMapper;
    }

    @Override
    public GeocodeRspDTO geocode(GeocodeReqDTO req) {
        if (AmapValues.isBlank(req.getAddress())) {
            throw new AmapException(AmapInfo.MISSING_REQUIRED_PARAMS);
        }
        RegionCenter scope = regions.resolveCity(req.getCity()).orElse(null);
        AddressMatchBO match = regions.matchAddress(req.getAddress(), scope);
        String text = req.getAddress().replaceAll("\\s+", "");

        List<GeocodeItemRspDTO> items = new ArrayList<>();
        findPoi(text, match, scope).map(this::poiItem).or(() -> Optional.ofNullable(match.getPath()).map(this::regionItem))
                .ifPresent(items::add);

        GeocodeRspDTO rsp = new GeocodeRspDTO();
        rsp.setStatus(AmapValues.STATUS_OK);
        rsp.setInfo(AmapValues.INFO_OK);
        rsp.setInfocode(AmapInfo.OK.infocode());
        rsp.setCount(Integer.toString(items.size()));
        rsp.setGeocodes(items);
        return rsp;
    }

    @Override
    public RegeoRspDTO reverseGeocode(RegeoReqDTO req) {
        if (AmapValues.isBlank(req.getLocation())) {
            throw new AmapException(AmapInfo.MISSING_REQUIRED_PARAMS);
        }
        double[] point = GeoMath.parseLocation(req.getLocation());
        if (point == null) {
            throw new AmapException(AmapInfo.INVALID_PARAMS);
        }
        String extensions = AmapValues.isBlank(req.getExtensions()) ? "base" : req.getExtensions().trim().toLowerCase();
        if (!extensions.equals("base") && !extensions.equals("all")) {
            throw new AmapException(AmapInfo.INVALID_PARAMS);
        }
        int radius = parseRadius(req.getRadius());
        double lng = point[0];
        double lat = point[1];
        if (!inChina(lng, lat)) {
            throw new AmapException(AmapInfo.INSUFFICIENT_ABROAD_PRIVILEGES);
        }

        List<PoiDistance> nearby = nearbyPois(lng, lat, radius);
        PoiDistance nearest = nearby.isEmpty() ? null : nearby.getFirst();
        boolean useNearest = nearest != null && nearest.meters() <= NEAR_POI_METERS;
        RegionCenter district = useNearest
                ? regions.find(nearest.poi().getAdcode()).orElseGet(() -> regions.nearestDistrict(lng, lat))
                : regions.nearestDistrict(lng, lat);
        RegionPathBO path = regions.path(district);

        AddressComponentRspDTO component = new AddressComponentRspDTO();
        component.setCountry("中国");
        component.setProvince(path.getProvince().getName());
        component.setCity(AmapValues.orEmpty(path.regeoCityName()));
        component.setCitycode(List.of());
        component.setDistrict(AmapValues.orEmpty(path.districtName()));
        component.setAdcode(district.getAdcode());
        component.setTownship(List.of());
        component.setTowncode(List.of());
        component.setNeighborhood(NameTypeRspDTO.empty());
        component.setBuilding(useNearest
                ? new NameTypeRspDTO(nearest.poi().getName(), nearest.poi().getType()) : NameTypeRspDTO.empty());
        component.setStreetNumber(streetNumber(nearby, lng, lat));
        component.setBusinessAreas(List.of());

        RegeocodeRspDTO regeocode = new RegeocodeRspDTO();
        regeocode.setFormattedAddress(path.fullName() + (useNearest ? nearest.poi().getName() : ""));
        regeocode.setAddressComponent(component);
        if (extensions.equals("all")) {
            regeocode.setPois(filterByType(nearby, req.getPoitype()).stream().limit(MAX_POIS).map(p -> regeoPoi(p, lng, lat)).toList());
            regeocode.setRoads(List.of());
            regeocode.setRoadinters(List.of());
            regeocode.setAois(List.of());
        }

        RegeoRspDTO rsp = new RegeoRspDTO();
        rsp.setStatus(AmapValues.STATUS_OK);
        rsp.setInfo(AmapValues.INFO_OK);
        rsp.setInfocode(AmapInfo.OK.infocode());
        rsp.setRegeocode(regeocode);
        return rsp;
    }

    // ---------------------------------------------------------------- 地理编码

    private record PoiHit(TestPoi poi, RegionPathBO path, boolean byAddress) {
    }

    /** 地址里含 POI 的门牌地址（优先）或名称；有识别出的区划 / 指定城市时 POI 必须在里面。匹配串最长的胜出，同长取 ID 小的。 */
    private Optional<PoiHit> findPoi(String text, AddressMatchBO match, RegionCenter scope) {
        PoiHit best = null;
        int bestScore = 0;
        for (TestPoi poi : poiMapper.selectAllOrdered()) {
            Optional<RegionCenter> region = regions.find(poi.getAdcode());
            if (region.isEmpty()
                    || (match.getPath() != null && !regions.within(region.get(), match.getPath().finest()))
                    || (scope != null && !regions.within(region.get(), scope))) {
                continue;
            }
            String address = poi.getAddress().replaceAll("\\s+", "");
            int score = 0;
            boolean byAddress = false;
            if (address.matches(".*\\d+号$") && text.contains(address)) {
                score = 1000 + address.length();
                byAddress = true;
            } else if (poi.getName().length() >= 2 && text.contains(poi.getName())) {
                score = poi.getName().length();
            }
            if (score > bestScore) {
                bestScore = score;
                best = new PoiHit(poi, regions.path(region.get()), byAddress);
            }
        }
        return Optional.ofNullable(best);
    }

    private GeocodeItemRspDTO poiItem(PoiHit hit) {
        TestPoi poi = hit.poi();
        GeocodeItemRspDTO item = baseItem(hit.path());
        item.setFormattedAddress(hit.path().fullName() + (hit.byAddress() ? poi.getAddress() : poi.getName()));
        Matcher m = STREET_NUMBER.matcher(poi.getAddress());
        if (m.matches()) {
            item.setStreet(m.group(1));
            item.setNumber(hit.byAddress() ? m.group(2) : List.of());
        }
        item.setLocation(GeoMath.location(poi.getLng(), poi.getLat()));
        item.setLevel(hit.byAddress() ? "门牌号" : "兴趣点");
        return item;
    }

    private GeocodeItemRspDTO regionItem(RegionPathBO path) {
        RegionCenter finest = path.finest();
        GeocodeItemRspDTO item = baseItem(path);
        item.setFormattedAddress(path.fullName());
        item.setLocation(GeoMath.location(finest.getLng(), finest.getLat()));
        item.setLevel(switch (finest.getLevel()) {
            case RegionCenter.LEVEL_PROVINCE -> "省";
            case RegionCenter.LEVEL_CITY -> "市";
            default -> "区县";
        });
        return item;
    }

    private static GeocodeItemRspDTO baseItem(RegionPathBO path) {
        GeocodeItemRspDTO item = new GeocodeItemRspDTO();
        item.setCountry("中国");
        item.setProvince(path.getProvince().getName());
        item.setCitycode(List.of());
        item.setCity(AmapValues.orEmpty(path.geocodeCityName()));
        item.setDistrict(AmapValues.orEmpty(path.districtName()));
        item.setTownship(List.of());
        item.setNeighborhood(NameTypeRspDTO.empty());
        item.setBuilding(NameTypeRspDTO.empty());
        item.setAdcode(path.finest().getAdcode());
        item.setStreet(List.of());
        item.setNumber(List.of());
        return item;
    }

    // ---------------------------------------------------------------- 逆地理编码

    private record PoiDistance(TestPoi poi, double meters) {
    }

    private List<PoiDistance> nearbyPois(double lng, double lat, int radius) {
        List<PoiDistance> result = new ArrayList<>();
        for (TestPoi poi : poiMapper.selectAllOrdered()) {
            double meters = GeoMath.meters(lng, lat, poi.getLng().doubleValue(), poi.getLat().doubleValue());
            if (meters <= radius) {
                result.add(new PoiDistance(poi, meters));
            }
        }
        result.sort(Comparator.comparingDouble(PoiDistance::meters).thenComparing(p -> p.poi().getId()));
        return result;
    }

    private static List<PoiDistance> filterByType(List<PoiDistance> pois, String poitype) {
        List<String> types = PoiTypes.parse(poitype);
        return pois.stream().filter(p -> PoiTypes.matches(p.poi(), types)).toList();
    }

    private static StreetNumberRspDTO streetNumber(List<PoiDistance> nearby, double lng, double lat) {
        for (PoiDistance p : nearby) {
            Matcher m = STREET_NUMBER.matcher(p.poi().getAddress());
            if (m.matches()) {
                double poiLng = p.poi().getLng().doubleValue();
                double poiLat = p.poi().getLat().doubleValue();
                return new StreetNumberRspDTO(m.group(1), m.group(2), GeoMath.location(p.poi().getLng(), p.poi().getLat()),
                        GeoMath.direction(lng, lat, poiLng, poiLat), String.format("%.4f", p.meters()));
            }
        }
        return StreetNumberRspDTO.empty();
    }

    private static RegeoPoiRspDTO regeoPoi(PoiDistance p, double lng, double lat) {
        TestPoi poi = p.poi();
        RegeoPoiRspDTO dto = new RegeoPoiRspDTO();
        dto.setId(PoiIds.of(poi.getId()));
        dto.setName(poi.getName());
        dto.setType(poi.getType());
        dto.setTel(AmapValues.orEmpty(poi.getTel()));
        dto.setDirection(GeoMath.direction(lng, lat, poi.getLng().doubleValue(), poi.getLat().doubleValue()));
        dto.setDistance(String.format("%.4f", p.meters()));
        dto.setLocation(GeoMath.location(poi.getLng(), poi.getLat()));
        dto.setAddress(poi.getAddress());
        dto.setBusinessarea(List.of());
        return dto;
    }

    private static int parseRadius(String radius) {
        if (AmapValues.isBlank(radius)) {
            return DEFAULT_RADIUS;
        }
        try {
            int value = Integer.parseInt(radius.trim());
            if (value < 0 || value > MAX_RADIUS) {
                throw new AmapException(AmapInfo.INVALID_PARAMS);
            }
            return value;
        } catch (NumberFormatException e) {
            throw new AmapException(AmapInfo.INVALID_PARAMS);
        }
    }

    /** 中国大致的经纬度范围（矩形，粗略）。 */
    private static boolean inChina(double lng, double lat) {
        return lng >= 73.4 && lng <= 135.1 && lat >= 3.8 && lat <= 53.6;
    }
}
