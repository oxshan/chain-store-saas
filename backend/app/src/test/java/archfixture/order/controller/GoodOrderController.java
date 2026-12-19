package archfixture.order.controller;

import archfixture.order.dto.GoodOrderRspDTO;
import archfixture.order.service.GoodOrderService;
import com.chainstore.common.web.ApiResponse;
import org.springframework.web.bind.annotation.RestController;

/** 合规：位于 controller 包、以 Controller 结尾、只依赖 Service 接口、只返回 DTO。 */
@RestController
public class GoodOrderController {

    private final GoodOrderService service;

    public GoodOrderController(GoodOrderService service) {
        this.service = service;
    }

    public ApiResponse<GoodOrderRspDTO> detail(long id) {
        return ApiResponse.ok(service.detail(id));
    }
}
