package com.chainstore.common.geo.dto;

import com.chainstore.common.geo.enums.GeoMatchLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 地理编码结果。区划编码是 6 位、与 {@code sys_region} 一致；认到哪一级就填到哪一级，更细的为 null。
 * 直辖市的市级编码是 {@code XX0100}（sys_region 里的"市辖区"）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GeocodeResult {

    /** 坐标 */
    private GeoPoint location;
    /** 匹配级别：只到省 / 市 / 区县时坐标是那一级的中心点 */
    private GeoMatchLevel level;
    /** 规范化后的地址，如 上海市静安区南京西路1618号 */
    private String formattedAddress;
    private String provinceCode;
    /** 只认到省时为 null */
    private String cityCode;
    /** 只认到省 / 市、或者不设区的市时为 null */
    private String districtCode;
    private String provinceName;
    /** 城市名；直辖市为直辖市名；只认到省时为 null */
    private String cityName;
    private String districtName;
}
