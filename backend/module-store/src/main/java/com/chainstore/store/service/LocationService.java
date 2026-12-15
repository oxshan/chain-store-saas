package com.chainstore.store.service;

import com.chainstore.store.dto.LocationCreateReqDTO;
import com.chainstore.store.dto.LocationQueryReqDTO;
import com.chainstore.store.dto.LocationRspDTO;
import com.chainstore.store.dto.LocationStatusReqDTO;
import com.chainstore.store.dto.LocationUpdateReqDTO;
import java.util.List;

/** 商户后台门店 / 仓库管理服务。 */
public interface LocationService {

    List<LocationRspDTO> list(LocationQueryReqDTO query);

    LocationRspDTO get(long id);

    LocationRspDTO create(LocationCreateReqDTO request);

    LocationRspDTO update(long id, LocationUpdateReqDTO request);

    LocationRspDTO updateStatus(long id, LocationStatusReqDTO request);
}
