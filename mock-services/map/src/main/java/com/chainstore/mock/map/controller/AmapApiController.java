package com.chainstore.mock.map.controller;

import com.chainstore.mock.map.dto.AmapErrorRspDTO;
import com.chainstore.mock.map.dto.GeocodeReqDTO;
import com.chainstore.mock.map.dto.GeocodeRspDTO;
import com.chainstore.mock.map.dto.InputTipsReqDTO;
import com.chainstore.mock.map.dto.InputTipsRspDTO;
import com.chainstore.mock.map.dto.IpReqDTO;
import com.chainstore.mock.map.dto.IpRspDTO;
import com.chainstore.mock.map.dto.RegeoReqDTO;
import com.chainstore.mock.map.dto.RegeoRspDTO;
import com.chainstore.mock.map.enums.AmapInfo;
import com.chainstore.mock.map.service.AmapAuthService;
import com.chainstore.mock.map.service.GeocodeService;
import com.chainstore.mock.map.service.InputTipsService;
import com.chainstore.mock.map.service.IpLocateService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 高德 Web 服务 API v3 的 4 个接口。和高德一样：出错也是 HTTP 200，靠 {@code status / info / infocode} 区分；
 * 先校验 key，再校验数字签名，最后校验参数。
 */
@RestController
@RequestMapping("/v3")
public class AmapApiController {

    private final AmapAuthService auth;
    private final GeocodeService geocodeService;
    private final IpLocateService ipLocateService;
    private final InputTipsService inputTipsService;

    public AmapApiController(AmapAuthService auth, GeocodeService geocodeService, IpLocateService ipLocateService,
            InputTipsService inputTipsService) {
        this.auth = auth;
        this.geocodeService = geocodeService;
        this.ipLocateService = ipLocateService;
        this.inputTipsService = inputTipsService;
    }

    @GetMapping("/geocode/geo")
    public GeocodeRspDTO geocode(@ModelAttribute GeocodeReqDTO req, @RequestParam MultiValueMap<String, String> params) {
        auth.check(params);
        return geocodeService.geocode(req);
    }

    @GetMapping("/geocode/regeo")
    public RegeoRspDTO reverseGeocode(@ModelAttribute RegeoReqDTO req, @RequestParam MultiValueMap<String, String> params) {
        auth.check(params);
        return geocodeService.reverseGeocode(req);
    }

    @GetMapping("/ip")
    public IpRspDTO ip(@ModelAttribute IpReqDTO req, @RequestParam MultiValueMap<String, String> params,
            HttpServletRequest request) {
        auth.check(params);
        return ipLocateService.locate(req, request.getRemoteAddr());
    }

    @GetMapping("/assistant/inputtips")
    public InputTipsRspDTO inputTips(@ModelAttribute InputTipsReqDTO req, @RequestParam MultiValueMap<String, String> params) {
        auth.check(params);
        return inputTipsService.inputTips(req);
    }

    /** 其他路径：高德返回 SERVICE_NOT_AVAILABLE（"没有权限使用相应的服务或者请求接口的路径拼写错误"）。 */
    @RequestMapping("/**")
    public AmapErrorRspDTO unknownPath() {
        AmapInfo info = AmapInfo.SERVICE_NOT_AVAILABLE;
        return new AmapErrorRspDTO("0", info.name(), info.infocode());
    }
}
