package com.chainstore.mock.map.controller;

import com.chainstore.mock.map.dto.CallLogRspDTO;
import com.chainstore.mock.map.dto.PoiRspDTO;
import com.chainstore.mock.map.dto.PoiSaveReqDTO;
import com.chainstore.mock.map.service.CallLogService;
import com.chainstore.mock.map.service.PoiService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 网页 {@code GET /} 用的接口：调用记录、测试 POI 增删改查（不是高德的接口，不校验 key）。 */
@RestController
@RequestMapping("/api")
public class ConsoleApiController {

    private final CallLogService callLogService;
    private final PoiService poiService;

    public ConsoleApiController(CallLogService callLogService, PoiService poiService) {
        this.callLogService = callLogService;
        this.poiService = poiService;
    }

    @GetMapping("/calls")
    public List<CallLogRspDTO> calls(@RequestParam(required = false) String api, @RequestParam(defaultValue = "50") int limit) {
        return callLogService.recent(api, limit);
    }

    @GetMapping("/pois")
    public List<PoiRspDTO> pois() {
        return poiService.list();
    }

    @PostMapping("/pois")
    @ResponseStatus(HttpStatus.CREATED)
    public PoiRspDTO createPoi(@Valid @RequestBody PoiSaveReqDTO req) {
        return poiService.create(req);
    }

    @PutMapping("/pois/{id}")
    public PoiRspDTO updatePoi(@PathVariable long id, @Valid @RequestBody PoiSaveReqDTO req) {
        return poiService.update(id, req);
    }

    @DeleteMapping("/pois/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePoi(@PathVariable long id) {
        poiService.delete(id);
    }
}
