package com.chainstore.mock.map.service.impl;

import com.chainstore.mock.map.bo.AddressMatchBO;
import com.chainstore.mock.map.bo.RegionPathBO;
import com.chainstore.mock.map.mapper.RegionCenterMapper;
import com.chainstore.mock.map.model.RegionCenter;
import com.chainstore.mock.map.service.RegionService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;

/**
 * 区划数据整表读进内存（约 3300 行）。
 *
 * <p>地址识别规则（够模拟用，不追求和高德一样聪明）：
 * <ol>
 *   <li>省：全称或简称（去掉"省 / 市 / 自治区"等后缀）开头；</li>
 *   <li>市：在已识别的省里找，没识别出省就全国找；全称或简称（去掉"市 / 地区 / 盟"）；</li>
 *   <li>区县：只认全称，在已识别的市（或省）里找，都没识别出就全国找。</li>
 * </ol>
 * 简称容易误判（"南京西路"不是南京市、"北京路"不是北京市），所以简称只在后面紧跟着下级区划、或者地址到此结束、
 * 或者上一级已经识别出来时才算数。全国范围的同名区划（如两个朝阳区）优先取 scope 里的，其次取编码小的，保证每次结果一样。
 */
@Service
public class RegionServiceImpl implements RegionService {

    private static final List<String> PROVINCE_SUFFIXES =
            List.of("壮族自治区", "回族自治区", "维吾尔自治区", "自治区", "特别行政区", "省", "市");
    private static final List<String> CITY_SUFFIXES = List.of("地区", "市", "盟");
    /** 直辖市的市级占位名，不参与地址识别。 */
    private static final Set<String> PLACEHOLDER_NAMES = Set.of("市辖区", "县");

    private final RegionCenterMapper mapper;
    private volatile Snapshot snapshot;

    public RegionServiceImpl(RegionCenterMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<RegionCenter> find(String adcode) {
        return adcode == null ? Optional.empty() : Optional.ofNullable(snapshot().byAdcode.get(adcode.trim()));
    }

    @Override
    public RegionPathBO path(RegionCenter region) {
        Snapshot data = snapshot();
        RegionCenter province = null;
        RegionCenter city = null;
        RegionCenter district = null;
        for (RegionCenter current = region; current != null; current = data.byAdcode.get(current.getParentAdcode())) {
            switch (current.getLevel()) {
                case RegionCenter.LEVEL_PROVINCE -> province = current;
                case RegionCenter.LEVEL_CITY -> city = current;
                default -> district = current;
            }
        }
        return new RegionPathBO(province, city, district);
    }

    @Override
    public List<RegionCenter> all() {
        return snapshot().all;
    }

    @Override
    public Optional<RegionCenter> resolveCity(String city) {
        if (city == null || city.isBlank()) {
            return Optional.empty();
        }
        String text = city.trim();
        Snapshot data = snapshot();
        if (text.matches("\\d{6}")) {
            return Optional.ofNullable(data.byAdcode.get(text));
        }
        String lower = text.toLowerCase(Locale.ROOT);
        // 省、市优先于区县（"朝阳"既可能是朝阳市也可能是朝阳区）
        for (List<RegionCenter> level : List.of(data.provinces, data.cities, data.districts)) {
            for (RegionCenter region : level) {
                if (region.getName().equals(text) || text.equals(shortName(region))
                        || (!region.getPinyin().isEmpty() && region.getPinyin().equals(lower))) {
                    return Optional.of(region);
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public boolean within(RegionCenter region, RegionCenter scope) {
        if (scope == null) {
            return true;
        }
        for (RegionCenter current = region; current != null; current = snapshot().byAdcode.get(current.getParentAdcode())) {
            if (current.getAdcode().equals(scope.getAdcode())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public AddressMatchBO matchAddress(String address, RegionCenter scope) {
        String rest = normalize(address);
        Snapshot data = snapshot();

        RegionCenter province = matchFull(rest, data.provinces);
        if (province != null) {
            rest = rest.substring(province.getName().length());
        } else {
            province = matchShort(rest, data.provinces, false);
            if (province != null) {
                rest = rest.substring(shortName(province).length());
            }
        }

        RegionCenter city = null;
        boolean municipality = province != null && new RegionPathBO(province, null, null).municipality();
        if (!municipality) {
            final RegionCenter p = province;
            List<RegionCenter> candidates = filter(data.cities, c -> p == null || p.getAdcode().equals(c.getParentAdcode()), scope);
            city = matchFull(rest, candidates);
            if (city != null) {
                rest = rest.substring(city.getName().length());
            } else {
                city = matchShort(rest, candidates, province != null);
                if (city != null) {
                    rest = rest.substring(shortName(city).length());
                }
            }
        }

        final RegionCenter p = province;
        final RegionCenter c = city;
        List<RegionCenter> candidates = filter(data.districts,
                d -> c != null ? c.getAdcode().equals(d.getParentAdcode()) : p == null || within(d, p), scope);
        RegionCenter district = matchFull(rest, candidates);
        if (district != null) {
            rest = rest.substring(district.getName().length());
        }

        RegionCenter finest = district != null ? district : city != null ? city : province;
        if (finest == null) {
            return new AddressMatchBO(null, rest);
        }
        return new AddressMatchBO(path(finest), rest);
    }

    @Override
    public RegionCenter nearestDistrict(double lng, double lat) {
        Snapshot data = snapshot();
        RegionCenter best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < data.leaves.size(); i++) {
            double distance = GeoMath.meters(lng, lat, data.leafLng[i], data.leafLat[i]);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = data.leaves.get(i);
            }
        }
        return best;
    }

    /** 简称：省去掉"省 / 自治区"等，市去掉"市 / 地区 / 盟"；剩下不足 2 个字或者是区县时为 null。 */
    static String shortName(RegionCenter region) {
        List<String> suffixes = switch (region.getLevel()) {
            case RegionCenter.LEVEL_PROVINCE -> PROVINCE_SUFFIXES;
            case RegionCenter.LEVEL_CITY -> CITY_SUFFIXES;
            default -> List.of();
        };
        for (String suffix : suffixes) {
            String name = region.getName();
            if (name.endsWith(suffix) && name.length() - suffix.length() >= 2) {
                return name.substring(0, name.length() - suffix.length());
            }
        }
        return null;
    }

    private static String normalize(String address) {
        String text = address == null ? "" : address.replaceAll("\\s+", "");
        for (String prefix : List.of("中华人民共和国", "中国")) {
            if (text.startsWith(prefix)) {
                text = text.substring(prefix.length());
            }
        }
        return text;
    }

    /** 在候选里找全称开头的，名字长的优先。 */
    private static RegionCenter matchFull(String text, List<RegionCenter> candidates) {
        RegionCenter best = null;
        for (RegionCenter region : candidates) {
            if (text.startsWith(region.getName()) && (best == null || region.getName().length() > best.getName().length())) {
                best = region;
            }
        }
        return best;
    }

    /** 简称开头：上一级已识别，或后面紧跟下级区划的全称 / 简称，或地址到此结束，才算数。 */
    private RegionCenter matchShort(String text, List<RegionCenter> candidates, boolean parentMatched) {
        RegionCenter best = null;
        for (RegionCenter region : candidates) {
            String shortName = shortName(region);
            if (shortName == null || !text.startsWith(shortName)
                    || (best != null && shortName.length() <= shortName(best).length())) {
                continue;
            }
            String after = text.substring(shortName.length());
            if (parentMatched || after.isEmpty() || startsWithDescendant(after, region)) {
                best = region;
            }
        }
        return best;
    }

    private boolean startsWithDescendant(String text, RegionCenter region) {
        for (RegionCenter child : snapshot().children.getOrDefault(region.getAdcode(), List.of())) {
            String shortName = shortName(child);
            if ((!PLACEHOLDER_NAMES.contains(child.getName()) && text.startsWith(child.getName()))
                    || (shortName != null && text.startsWith(shortName))
                    || startsWithDescendant(text, child)) {
                return true;
            }
        }
        return false;
    }

    /** 过滤候选；scope 里的排在前面（matchFull 同长度时取先出现的）。 */
    private List<RegionCenter> filter(List<RegionCenter> source, Predicate<RegionCenter> condition, RegionCenter scope) {
        List<RegionCenter> inScope = new ArrayList<>();
        List<RegionCenter> others = new ArrayList<>();
        for (RegionCenter region : source) {
            if (!condition.test(region)) {
                continue;
            }
            (scope != null && within(region, scope) ? inScope : others).add(region);
        }
        inScope.addAll(others);
        return inScope;
    }

    private Snapshot snapshot() {
        Snapshot current = snapshot;
        if (current == null) {
            synchronized (this) {
                current = snapshot;
                if (current == null) {
                    current = new Snapshot(mapper.selectAllOrdered());
                    snapshot = current;
                }
            }
        }
        return current;
    }

    private static final class Snapshot {

        final List<RegionCenter> all;
        final Map<String, RegionCenter> byAdcode = new HashMap<>();
        final Map<String, List<RegionCenter>> children = new HashMap<>();
        final List<RegionCenter> provinces = new ArrayList<>();
        /** 真正的地级区划：去掉直辖市的"市辖区 / 县"和"省直辖县级行政区划" */
        final List<RegionCenter> cities = new ArrayList<>();
        final List<RegionCenter> districts = new ArrayList<>();
        /** 逆地理编码的候选：区县和不设区的市，去掉没有真实坐标的 */
        final List<RegionCenter> leaves = new ArrayList<>();
        final double[] leafLng;
        final double[] leafLat;

        Snapshot(List<RegionCenter> rows) {
            this.all = List.copyOf(rows);
            for (RegionCenter row : rows) {
                byAdcode.put(row.getAdcode(), row);
                children.computeIfAbsent(row.getParentAdcode(), k -> new ArrayList<>()).add(row);
            }
            for (RegionCenter row : rows) {
                switch (row.getLevel()) {
                    case RegionCenter.LEVEL_PROVINCE -> provinces.add(row);
                    case RegionCenter.LEVEL_CITY -> {
                        if (!PLACEHOLDER_NAMES.contains(row.getName()) && !row.getName().contains("直辖县级")) {
                            cities.add(row);
                        }
                    }
                    default -> districts.add(row);
                }
                boolean leaf = row.getLevel() == RegionCenter.LEVEL_DISTRICT
                        || (row.getLevel() == RegionCenter.LEVEL_CITY && !children.containsKey(row.getAdcode()));
                if (leaf && !Boolean.TRUE.equals(row.getApproximate())) {
                    leaves.add(row);
                }
            }
            leaves.sort(Comparator.comparing(RegionCenter::getAdcode));
            leafLng = new double[leaves.size()];
            leafLat = new double[leaves.size()];
            for (int i = 0; i < leaves.size(); i++) {
                leafLng[i] = leaves.get(i).getLng().doubleValue();
                leafLat[i] = leaves.get(i).getLat().doubleValue();
            }
        }
    }
}
