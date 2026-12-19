package archfixture.order.api;

import archfixture.order.model.GoodOrderEntity;

/** 违规：api 把本模块 model 实体暴露出去。 */
public interface LeakyOrderApi {
    GoodOrderEntity find(long id);
}
