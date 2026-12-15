package com.chainstore.common.region;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * 行政区划查询：省市区三级级联、编码校验、编码转名称。供各模块使用（地址、门店、运费模板）。
 *
 * <p>{@code sys_region} 是只由迁移脚本写入的字典表（约 3300 行），首次使用时整表读进内存，之后不再查库；
 * 迁移脚本更新数据后重启生效。
 */
public class RegionService {

    /** 省级的上级编码。 */
    public static final String ROOT = "0";

    private final JdbcClient jdbc;
    private volatile Snapshot snapshot;

    public RegionService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 某个上级下面的区划，按编码升序；parentCode 为空或 {@value #ROOT} 返回全部省。上级不存在返回空列表。 */
    public List<Region> children(String parentCode) {
        String parent = parentCode == null || parentCode.isBlank() ? ROOT : parentCode.trim();
        return snapshot().children.getOrDefault(parent, List.of());
    }

    public Optional<Region> find(String code) {
        return code == null ? Optional.empty() : Optional.ofNullable(snapshot().byCode.get(code));
    }

    /**
     * 校验一组省 / 市 / 区编码并解析出各级区划。
     *
     * <p>要求：省是一级；市是该省的下级；市有区县时区必填且属于该市，市没有区县时（不设区的市）区必须为空。
     *
     * @return 不合法时为空
     */
    public Optional<RegionPath> resolve(String provinceCode, String cityCode, String districtCode) {
        Snapshot data = snapshot();
        Region province = provinceCode == null ? null : data.byCode.get(provinceCode);
        Region city = cityCode == null ? null : data.byCode.get(cityCode);
        if (province == null || province.level() != Region.LEVEL_PROVINCE
                || city == null || city.level() != Region.LEVEL_CITY || !city.parentCode().equals(province.code())) {
            return Optional.empty();
        }
        boolean hasDistrict = districtCode != null && !districtCode.isBlank();
        if (city.leaf()) {
            return hasDistrict ? Optional.empty() : Optional.of(new RegionPath(province, city, null));
        }
        Region district = hasDistrict ? data.byCode.get(districtCode) : null;
        if (district == null || district.level() != Region.LEVEL_DISTRICT || !district.parentCode().equals(city.code())) {
            return Optional.empty();
        }
        return Optional.of(new RegionPath(province, city, district));
    }

    /** 一组已校验的省 / 市 / 区；不设区的市 {@code district} 为 null。 */
    public record RegionPath(Region province, Region city, Region district) {
    }

    private Snapshot snapshot() {
        Snapshot current = snapshot;
        if (current == null) {
            synchronized (this) {
                current = snapshot;
                if (current == null) {
                    current = load();
                    snapshot = current;
                }
            }
        }
        return current;
    }

    private Snapshot load() {
        record Row(String code, String parentCode, String name, int level) {
        }
        List<Row> rows = jdbc.sql("SELECT code, parent_code, name, level FROM sys_region ORDER BY code")
                .query((rs, i) -> new Row(rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4))).list();
        Map<String, Integer> childCount = new HashMap<>();
        for (Row row : rows) {
            childCount.merge(row.parentCode(), 1, Integer::sum);
        }
        Map<String, Region> byCode = new HashMap<>(rows.size() * 2);
        Map<String, List<Region>> children = new HashMap<>();
        for (Row row : rows) {
            Region region = new Region(row.code(), row.parentCode(), row.name(), row.level(), !childCount.containsKey(row.code()));
            byCode.put(region.code(), region);
            children.computeIfAbsent(region.parentCode(), k -> new ArrayList<>()).add(region);
        }
        children.replaceAll((k, v) -> List.copyOf(v));
        return new Snapshot(Map.copyOf(byCode), Map.copyOf(children));
    }

    private record Snapshot(Map<String, Region> byCode, Map<String, List<Region>> children) {
    }
}
