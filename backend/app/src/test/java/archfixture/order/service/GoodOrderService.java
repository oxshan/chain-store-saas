package archfixture.order.service;

import archfixture.order.dto.GoodOrderRspDTO;

/** 合规：Service 接口。 */
public interface GoodOrderService {
    GoodOrderRspDTO detail(long id);
}
