package com.chainstore.common.geo;

import com.chainstore.common.geo.dto.GeoPoint;
import com.chainstore.common.geo.dto.GeocodeResult;
import com.chainstore.common.geo.dto.InputTip;
import com.chainstore.common.geo.dto.IpLocation;
import com.chainstore.common.geo.dto.ReverseGeocodeResult;
import java.util.List;
import java.util.Optional;

/**
 * 地图服务（地理编码、逆地理编码、IP 定位、输入提示）。第一期对接仿高德 Web 服务 API 的地图模拟服务（{@code mock-services/map}），
 * 换真实高德时只改 base URL 和 Key。返回我们自己的结构，不把高德的字段漏给业务。
 *
 * <p>坐标都是 GCJ-02（高德坐标系），与 {@code store_location.lat / lng} 一致。两点距离用
 * {@link com.chainstore.common.geo.util.GeoDistance}。
 *
 * <p>失败时抛 {@link com.chainstore.common.error.BizException}：没配 Key 是 {@link GeoErrorCode#GEO_DISABLED}；
 * 地图服务拒绝（Key / 签名不对等）或网络失败是 {@link GeoErrorCode#GEO_UNAVAILABLE}；限流是 {@link GeoErrorCode#GEO_BUSY}；
 * 参数被地图服务判为无效是 {@link GeoErrorCode#GEO_REQUEST_INVALID}。
 */
public interface GeoClient {

    /** 是否已配置（没配 Key 时为 false，其他方法都抛 {@link GeoErrorCode#GEO_DISABLED}）。 */
    boolean enabled();

    /**
     * 地址 → 坐标。
     *
     * @param address 结构化地址，如 上海市静安区南京西路1618号；不能为空
     * @param city    限定城市（中文名、adcode），可为 null
     * @return 认不出地址时为空；只认到省 / 市 / 区县时返回那一级的中心点，看 {@link GeocodeResult#getLevel()}
     */
    Optional<GeocodeResult> geocode(String address, String city);

    /**
     * 坐标 → 地址。
     *
     * @param point       坐标
     * @param includePois 是否同时返回附近的 POI
     * @return 坐标不在任何区县内时为空
     */
    Optional<ReverseGeocodeResult> reverseGeocode(GeoPoint point, boolean includePois);

    /**
     * IP → 城市。
     *
     * @param ip 顾客的 IP（IPv4）；传 null 时地图服务按请求来源（也就是我们服务器的 IP）定位，一般没有意义
     * @return 局域网 IP、非法 IP、国外 IP 为空
     */
    Optional<IpLocation> locateIp(String ip);

    /**
     * 输入提示（地址联想）。
     *
     * @param keywords 关键词；不能为空
     * @param city     优先返回这个城市的结果（adcode 或中文名），可为 null
     * @param near     优先返回这个位置附近的结果（需要同时给 city），可为 null
     * @return 最多 10 条；没有时为空列表
     */
    List<InputTip> inputTips(String keywords, String city, GeoPoint near);
}
