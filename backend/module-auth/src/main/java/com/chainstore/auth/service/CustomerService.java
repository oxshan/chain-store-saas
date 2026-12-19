package com.chainstore.auth.service;

import com.chainstore.auth.dto.CustomerLoginRspDTO;
import com.chainstore.auth.dto.CustomerProfileUpdateReqDTO;
import com.chainstore.auth.dto.CustomerRspDTO;
import com.chainstore.platform.api.ShopRef;

/** 顾客：验证码登录（不存在则注册）、资料。顾客是平台级的，与商户无关。 */
public interface CustomerService {

    CustomerLoginRspDTO loginBySms(ShopRef shop, String phone, String code);

    CustomerRspDTO profile(long customerId);

    CustomerRspDTO updateProfile(long customerId, CustomerProfileUpdateReqDTO request);

    /** token 有效但账号已不存在或被停用：按登录失效处理（401）。 */
    void requireActive(long customerId);
}
