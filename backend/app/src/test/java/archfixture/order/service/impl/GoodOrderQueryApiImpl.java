package archfixture.order.service.impl;

import archfixture.order.api.OrderQueryApi;
import com.chainstore.common.web.ApiResponse;

/** 合规：api 接口实现位于 service.impl。 */
public class GoodOrderQueryApiImpl implements OrderQueryApi {
    @Override
    public ApiResponse<Long> countOrders() {
        return ApiResponse.ok(1L);
    }
}
