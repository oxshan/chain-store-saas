package archfixture.order.service;

import archfixture.order.api.OrderQueryApi;
import com.chainstore.common.web.ApiResponse;

/** 违规：跨模块 api 接口的实现没有放在 service.impl 或 config 包。 */
public class BadOrderApiImplInWrongPackage implements OrderQueryApi {
    @Override
    public ApiResponse<Long> countOrders() {
        return ApiResponse.ok(0L);
    }
}
