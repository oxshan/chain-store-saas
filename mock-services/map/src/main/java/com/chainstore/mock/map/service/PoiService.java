package com.chainstore.mock.map.service;

import com.chainstore.mock.map.dto.PoiRspDTO;
import com.chainstore.mock.map.dto.PoiSaveReqDTO;
import java.util.List;

/** 测试 POI 的增删改查（网页用）。 */
public interface PoiService {

    List<PoiRspDTO> list();

    PoiRspDTO create(PoiSaveReqDTO req);

    /** @throws org.springframework.web.server.ResponseStatusException 404：POI 不存在 */
    PoiRspDTO update(long id, PoiSaveReqDTO req);

    /** @throws org.springframework.web.server.ResponseStatusException 404：POI 不存在 */
    void delete(long id);
}
