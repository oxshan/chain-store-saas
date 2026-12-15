package com.chainstore.mock.map.convert;

import com.chainstore.mock.map.dto.PoiRspDTO;
import com.chainstore.mock.map.dto.PoiSaveReqDTO;
import com.chainstore.mock.map.model.TestPoi;

public final class PoiConvert {

    private PoiConvert() {
    }

    public static PoiRspDTO toRsp(TestPoi poi, String district) {
        PoiRspDTO dto = new PoiRspDTO();
        dto.setId(poi.getId());
        dto.setName(poi.getName());
        dto.setType(poi.getType());
        dto.setTypecode(poi.getTypecode());
        dto.setAdcode(poi.getAdcode());
        dto.setDistrict(district);
        dto.setAddress(poi.getAddress());
        dto.setLng(poi.getLng());
        dto.setLat(poi.getLat());
        dto.setTel(poi.getTel());
        dto.setUpdatedAt(poi.getUpdatedAt());
        return dto;
    }

    /** 把请求里的字段写进实体（不动 id 和时间）。 */
    public static void apply(PoiSaveReqDTO req, TestPoi poi) {
        poi.setName(req.getName().trim());
        poi.setType(req.getType().trim());
        poi.setTypecode(req.getTypecode());
        poi.setAdcode(req.getAdcode());
        poi.setAddress(req.getAddress().trim());
        poi.setLng(req.getLng());
        poi.setLat(req.getLat());
        poi.setTel(req.getTel() == null || req.getTel().isBlank() ? null : req.getTel().trim());
    }
}
