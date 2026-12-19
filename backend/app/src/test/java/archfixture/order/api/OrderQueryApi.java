package archfixture.order.api;

import com.chainstore.common.web.ApiResponse;

/** 合规：api 仅依赖本模块 api 与 common。 */
public interface OrderQueryApi {
    ApiResponse<Long> countOrders();
}
