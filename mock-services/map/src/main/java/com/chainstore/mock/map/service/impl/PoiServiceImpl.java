package com.chainstore.mock.map.service.impl;

import com.chainstore.mock.map.convert.PoiConvert;
import com.chainstore.mock.map.dto.PoiRspDTO;
import com.chainstore.mock.map.dto.PoiSaveReqDTO;
import com.chainstore.mock.map.mapper.TestPoiMapper;
import com.chainstore.mock.map.model.RegionCenter;
import com.chainstore.mock.map.model.TestPoi;
import com.chainstore.mock.map.service.PoiService;
import com.chainstore.mock.map.service.RegionService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PoiServiceImpl implements PoiService {

    private final TestPoiMapper mapper;
    private final RegionService regions;
    private final Clock clock;

    public PoiServiceImpl(TestPoiMapper mapper, RegionService regions, Clock clock) {
        this.mapper = mapper;
        this.regions = regions;
        this.clock = clock;
    }

    @Override
    public List<PoiRspDTO> list() {
        return mapper.selectAllOrdered().stream().map(this::toRsp).toList();
    }

    @Override
    public PoiRspDTO create(PoiSaveReqDTO req) {
        checkDistrict(req.getAdcode());
        TestPoi poi = new TestPoi();
        PoiConvert.apply(req, poi);
        LocalDateTime now = LocalDateTime.now(clock);
        poi.setCreatedAt(now);
        poi.setUpdatedAt(now);
        mapper.insert(poi);
        return toRsp(poi);
    }

    @Override
    public PoiRspDTO update(long id, PoiSaveReqDTO req) {
        TestPoi poi = mapper.selectById(id);
        if (poi == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "POI 不存在");
        }
        checkDistrict(req.getAdcode());
        PoiConvert.apply(req, poi);
        poi.setUpdatedAt(LocalDateTime.now(clock));
        mapper.updateById(poi);
        return toRsp(poi);
    }

    @Override
    public void delete(long id) {
        if (mapper.deleteById(id) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "POI 不存在");
        }
    }

    /** POI 必须挂在区县（或不设区的市）上。 */
    private void checkDistrict(String adcode) {
        RegionCenter region = regions.find(adcode).orElse(null);
        boolean leaf = region != null && (region.getLevel() == RegionCenter.LEVEL_DISTRICT
                || (region.getLevel() == RegionCenter.LEVEL_CITY && regions.all().stream().noneMatch(r -> adcode.equals(r.getParentAdcode()))));
        if (!leaf) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "区县编码不存在：" + adcode);
        }
    }

    private PoiRspDTO toRsp(TestPoi poi) {
        String district = regions.find(poi.getAdcode()).map(r -> regions.path(r).fullName()).orElse(null);
        return PoiConvert.toRsp(poi, district);
    }
}
