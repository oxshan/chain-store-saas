package com.chainstore.order.service;

import com.chainstore.order.dto.CartAddReqDTO;
import com.chainstore.order.dto.CartRspDTO;
import com.chainstore.order.dto.CartSelectionReqDTO;
import com.chainstore.order.dto.CartUpdateReqDTO;

public interface CartService {

    CartRspDTO get(String shopCode, long customerId, long storeId);

    CartRspDTO add(String shopCode, long customerId, CartAddReqDTO request);

    CartRspDTO update(String shopCode, long customerId, long id, CartUpdateReqDTO request);

    CartRspDTO select(String shopCode, long customerId, CartSelectionReqDTO request);

    CartRspDTO delete(String shopCode, long customerId, long id, long storeId);

    CartRspDTO clearInvalid(String shopCode, long customerId, long storeId);
}
