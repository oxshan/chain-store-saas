package com.chainstore.mock.map.bo;

import com.chainstore.mock.map.model.RegionCenter;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一个区划所在的省 / 市 / 区县。{@code city}、{@code district} 可能为 null（只到省或市）。
 *
 * <p>和高德的显示规则：直辖市的市级在 sys_region 里叫"市辖区" / "县"，显示时用直辖市名；
 * "省直辖县级行政区划"不是真正的市，逆地理编码的 city 为空，地理编码的 city 用县级市自己的名字。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RegionPathBO {

    private static final Set<String> MUNICIPALITIES = Set.of("110000", "120000", "310000", "500000");

    private RegionCenter province;
    private RegionCenter city;
    private RegionCenter district;

    /** 匹配到的最细一级。 */
    public RegionCenter finest() {
        return district != null ? district : city != null ? city : province;
    }

    public boolean municipality() {
        return province != null && MUNICIPALITIES.contains(province.getAdcode());
    }

    /** 省直辖县级行政区划（如济源、仙桃）。 */
    public boolean directCounty() {
        return city != null && city.getName().contains("直辖县级");
    }

    /** 地理编码 / IP 定位的 city：直辖市用直辖市名；省直辖县用县级市名；只到省时为 null。 */
    public String geocodeCityName() {
        if (municipality()) {
            return province.getName();
        }
        if (directCounty()) {
            return district == null ? null : district.getName();
        }
        return city == null ? null : city.getName();
    }

    /** 逆地理编码的 city：直辖市、省直辖县为 null（高德返回空）。 */
    public String regeoCityName() {
        return municipality() || directCounty() || city == null ? null : city.getName();
    }

    public String districtName() {
        return district == null ? null : district.getName();
    }

    /** 省 + 市 + 区（直辖市、省直辖县不重复写市），如 上海市静安区、浙江省杭州市西湖区、河南省济源市。 */
    public String fullName() {
        StringBuilder sb = new StringBuilder(province.getName());
        if (city != null && !municipality() && !directCounty()) {
            sb.append(city.getName());
        }
        if (district != null) {
            sb.append(district.getName());
        }
        return sb.toString();
    }

    /** 输入提示的 district：省+市+区，直辖市为 市+区。和 {@link #fullName()} 一样。 */
    public String tipDistrict() {
        return fullName();
    }
}
