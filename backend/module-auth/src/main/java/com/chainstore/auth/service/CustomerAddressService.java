package com.chainstore.auth.service;

import com.chainstore.auth.dto.CustomerAddressReqDTO;
import com.chainstore.auth.dto.CustomerAddressRspDTO;
import java.util.List;

/** 顾客收货地址管理（平台级，跟着顾客账号走，跨商户复用）。 */
public interface CustomerAddressService {

    /** 每个顾客最多保存的地址数 */
    int MAX_ADDRESSES = 20;

    /** 默认地址在最前，其余按创建先后倒序。 */
    List<CustomerAddressRspDTO> list(long customerId);

    CustomerAddressRspDTO create(long customerId, CustomerAddressReqDTO request);

    CustomerAddressRspDTO update(long customerId, long addressId, CustomerAddressReqDTO request);

    void delete(long customerId, long addressId);

    CustomerAddressRspDTO setDefault(long customerId, long addressId);
}
