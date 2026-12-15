package com.chainstore.mock.map.service;

import com.chainstore.mock.map.dto.GeocodeReqDTO;
import com.chainstore.mock.map.dto.GeocodeRspDTO;
import com.chainstore.mock.map.dto.RegeoReqDTO;
import com.chainstore.mock.map.dto.RegeoRspDTO;

/** 地理编码 / 逆地理编码。参数不合法时抛 {@link AmapException}。 */
public interface GeocodeService {

    GeocodeRspDTO geocode(GeocodeReqDTO req);

    RegeoRspDTO reverseGeocode(RegeoReqDTO req);
}
