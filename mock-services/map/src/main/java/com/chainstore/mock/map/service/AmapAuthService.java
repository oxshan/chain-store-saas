package com.chainstore.mock.map.service;

import java.util.List;
import java.util.Map;

/** 校验 key 与数字签名 sig。 */
public interface AmapAuthService {

    /**
     * @param params 请求的全部查询参数（解码后的值）
     * @throws AmapException key 缺失或不对（INVALID_USER_KEY）、开启了数字签名但 sig 缺失或不对（INVALID_USER_SIGNATURE）
     */
    void check(Map<String, List<String>> params);
}
