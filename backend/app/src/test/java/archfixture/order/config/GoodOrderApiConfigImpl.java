package archfixture.order.config;

import archfixture.order.api.OrderQueryApi;
import com.chainstore.common.web.ApiResponse;

/** 合规：api 接口实现位于 config 包。 */
public class GoodOrderApiConfigImpl implements OrderQueryApi {
    @Override
    public ApiResponse<Long> countOrders() {
        return ApiResponse.ok(2L);
    }
}
