package com.chainstore.common.geo.dto;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 逆地理编码结果。区划编码规则同 {@link GeocodeResult}。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReverseGeocodeResult {

    /** 地址描述，如 上海市静安区静安寺 */
    private String formattedAddress;
    private String provinceCode;
    /** 市级编码；直辖市为 XX0100 */
    private String cityCode;
    /** 区县编码；不设区的市为 null */
    private String districtCode;
    private String provinceName;
    /** 城市名；直辖市为直辖市名；省直辖县级市为 null */
    private String cityName;
    private String districtName;
    /** 附近的 POI（按距离升序）；没要求返回时为空列表 */
    @Builder.Default
    private List<NearbyPoi> pois = new ArrayList<>();
}
