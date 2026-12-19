package com.chainstore.mock.logistics.service;

import java.util.Map;

/** 仿快递 100 的实时查询与订阅业务处理。 */
public interface Kuaidi100Service {

    /** 实时查询：验签、校验参数，运单不存在时自动创建并返回全量轨迹。 */
    Map<String, Object> query(String customer, String sign, String signType, String param);

    /** 订阅：校验授权 key 与参数，登记回调信息并入队首次推送。 */
    Map<String, Object> subscribe(String schema, String param);
}
