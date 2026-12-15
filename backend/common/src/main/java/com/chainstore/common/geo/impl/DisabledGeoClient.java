package com.chainstore.common.geo.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.geo.GeoClient;
import com.chainstore.common.geo.GeoErrorCode;
import com.chainstore.common.geo.dto.GeoPoint;
import com.chainstore.common.geo.dto.GeocodeResult;
import com.chainstore.common.geo.dto.InputTip;
import com.chainstore.common.geo.dto.IpLocation;
import com.chainstore.common.geo.dto.ReverseGeocodeResult;
import java.util.List;
import java.util.Optional;

/** 没配地图 Key 时的实现：不阻塞启动，调用时报"地图服务未启用"。 */
public class DisabledGeoClient implements GeoClient {

    @Override
    public boolean enabled() {
        return false;
    }

    @Override
    public Optional<GeocodeResult> geocode(String address, String city) {
        throw new BizException(GeoErrorCode.GEO_DISABLED);
    }

    @Override
    public Optional<ReverseGeocodeResult> reverseGeocode(GeoPoint point, boolean includePois) {
        throw new BizException(GeoErrorCode.GEO_DISABLED);
    }

    @Override
    public Optional<IpLocation> locateIp(String ip) {
        throw new BizException(GeoErrorCode.GEO_DISABLED);
    }

    @Override
    public List<InputTip> inputTips(String keywords, String city, GeoPoint near) {
        throw new BizException(GeoErrorCode.GEO_DISABLED);
    }
}
