package com.chainstore.mock.map.service.impl;

import com.chainstore.mock.map.bo.RegionPathBO;
import com.chainstore.mock.map.dto.InputTipsReqDTO;
import com.chainstore.mock.map.dto.InputTipsRspDTO;
import com.chainstore.mock.map.dto.TipRspDTO;
import com.chainstore.mock.map.enums.AmapInfo;
import com.chainstore.mock.map.mapper.TestPoiMapper;
import com.chainstore.mock.map.model.RegionCenter;
import com.chainstore.mock.map.model.TestPoi;
import com.chainstore.mock.map.service.AmapException;
import com.chainstore.mock.map.service.InputTipsService;
import com.chainstore.mock.map.service.RegionService;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;

/**
 * 输入提示：名称以关键词开头的市 / 区县排在最前，然后是名称或地址含关键词的测试 POI（指定城市里的优先，给了 location 时按距离），
 * 最后是名称含关键词的其他市 / 区县。最多 {@value #MAX_TIPS} 条。
 */
@Service
public class InputTipsServiceImpl implements InputTipsService {

    private static final int MAX_TIPS = 10;
    /** 高德"地名地址信息"里地市级、区县级地名的分类码。 */
    private static final String TYPECODE_CITY = "190104";
    private static final String TYPECODE_DISTRICT = "190105";

    private final RegionService regions;
    private final TestPoiMapper poiMapper;

    public InputTipsServiceImpl(RegionService regions, TestPoiMapper poiMapper) {
        this.regions = regions;
        this.poiMapper = poiMapper;
    }

    @Override
    public InputTipsRspDTO inputTips(InputTipsReqDTO req) {
        if (AmapValues.isBlank(req.getKeywords())) {
            throw new AmapException(AmapInfo.MISSING_REQUIRED_PARAMS);
        }
        double[] near = null;
        if (!AmapValues.isBlank(req.getLocation())) {
            near = GeoMath.parseLocation(req.getLocation());
            if (near == null) {
                throw new AmapException(AmapInfo.INVALID_PARAMS);
            }
        }
        String keyword = req.getKeywords().trim().toLowerCase(Locale.ROOT);
        RegionCenter scope = regions.resolveCity(req.getCity()).orElse(null);
        boolean cityLimit = scope != null && "true".equalsIgnoreCase(trim(req.getCitylimit()));

        List<TipRspDTO> tips = new ArrayList<>();
        if (wantsPoi(req.getDatatype())) {
            List<RegionCenter> regionHits = regions.all().stream()
                    .filter(r -> r.getLevel() != RegionCenter.LEVEL_PROVINCE && !Boolean.TRUE.equals(r.getApproximate()))
                    .filter(r -> !r.getName().equals("市辖区") && !r.getName().equals("县") && !r.getName().contains("直辖县级"))
                    .filter(r -> r.getName().toLowerCase(Locale.ROOT).contains(keyword))
                    .filter(r -> !cityLimit || regions.within(r, scope))
                    .toList();
            regionHits.stream().filter(r -> r.getName().toLowerCase(Locale.ROOT).startsWith(keyword)).map(this::regionTip).forEach(tips::add);
            poiTips(keyword, scope, cityLimit, near, req.getType()).forEach(tips::add);
            regionHits.stream().filter(r -> !r.getName().toLowerCase(Locale.ROOT).startsWith(keyword)).map(this::regionTip).forEach(tips::add);
        }
        List<TipRspDTO> limited = tips.stream().limit(MAX_TIPS).toList();

        InputTipsRspDTO rsp = new InputTipsRspDTO();
        rsp.setStatus(AmapValues.STATUS_OK);
        rsp.setInfo(AmapValues.INFO_OK);
        rsp.setInfocode(AmapInfo.OK.infocode());
        rsp.setCount(Integer.toString(limited.size()));
        rsp.setTips(limited);
        return rsp;
    }

    private record ScoredPoi(TestPoi poi, RegionCenter region, boolean inScope, double meters) {
    }

    private List<TipRspDTO> poiTips(String keyword, RegionCenter scope, boolean cityLimit, double[] near, String type) {
        List<String> types = PoiTypes.parse(type);
        List<ScoredPoi> hits = new ArrayList<>();
        for (TestPoi poi : poiMapper.selectAllOrdered()) {
            RegionCenter region = regions.find(poi.getAdcode()).orElse(null);
            if (region == null) {
                continue;
            }
            boolean matches = poi.getName().toLowerCase(Locale.ROOT).contains(keyword)
                    || poi.getAddress().toLowerCase(Locale.ROOT).contains(keyword);
            boolean inScope = scope != null && regions.within(region, scope);
            if (!matches || (cityLimit && !inScope) || !PoiTypes.matches(poi, types)) {
                continue;
            }
            double meters = near == null ? 0 : GeoMath.meters(near[0], near[1], poi.getLng().doubleValue(), poi.getLat().doubleValue());
            hits.add(new ScoredPoi(poi, region, inScope, meters));
        }
        hits.sort(Comparator.comparing((ScoredPoi s) -> !s.inScope()).thenComparingDouble(ScoredPoi::meters)
                .thenComparing(s -> s.poi().getId()));
        return hits.stream().map(this::poiTip).toList();
    }

    private TipRspDTO poiTip(ScoredPoi hit) {
        TestPoi poi = hit.poi();
        TipRspDTO tip = new TipRspDTO();
        tip.setId(PoiIds.of(poi.getId()));
        tip.setName(poi.getName());
        tip.setDistrict(regions.path(hit.region()).tipDistrict());
        tip.setAdcode(poi.getAdcode());
        tip.setLocation(GeoMath.location(poi.getLng(), poi.getLat()));
        tip.setAddress(poi.getAddress());
        tip.setTypecode(poi.getTypecode());
        tip.setCity(List.of());
        return tip;
    }

    private TipRspDTO regionTip(RegionCenter region) {
        RegionPathBO path = regions.path(region);
        TipRspDTO tip = new TipRspDTO();
        tip.setId(List.of());
        tip.setName(region.getName());
        tip.setDistrict(path.tipDistrict());
        tip.setAdcode(region.getAdcode());
        tip.setLocation(List.of());
        tip.setAddress(List.of());
        tip.setTypecode(region.getLevel() == RegionCenter.LEVEL_CITY ? TYPECODE_CITY : TYPECODE_DISTRICT);
        tip.setCity(List.of());
        return tip;
    }

    /** datatype 为空或含 all / poi 时返回 POI 类数据；模拟服务没有公交站点和公交线路。 */
    private static boolean wantsPoi(String datatype) {
        if (AmapValues.isBlank(datatype)) {
            return true;
        }
        return Arrays.stream(datatype.toLowerCase(Locale.ROOT).split("\\|")).map(String::trim)
                .anyMatch(t -> t.equals("all") || t.equals("poi"));
    }

    private static String trim(String text) {
        return text == null ? null : text.trim();
    }
}
