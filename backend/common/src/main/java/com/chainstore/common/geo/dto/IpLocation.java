package com.chainstore.common.geo.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** IP 定位结果（城市级）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IpLocation {

    private String provinceCode;
    /** 市级编码；直辖市只能定位到省级时为 null */
    private String cityCode;
    private String provinceName;
    /** 城市名；直辖市为直辖市名 */
    private String cityName;
    /** 城市范围的西南角，可为 null */
    private GeoPoint southWest;
    /** 城市范围的东北角，可为 null */
    private GeoPoint northEast;
}
