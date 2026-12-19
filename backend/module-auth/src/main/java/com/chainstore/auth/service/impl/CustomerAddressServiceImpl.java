package com.chainstore.auth.service.impl;

import com.chainstore.auth.api.AuthErrorCode;
import com.chainstore.auth.convert.CustomerAddressConvert;
import com.chainstore.auth.dto.CustomerAddressReqDTO;
import com.chainstore.auth.dto.CustomerAddressRspDTO;
import com.chainstore.auth.mapper.CustomerAddressMapper;
import com.chainstore.auth.mapper.CustomerMapper;
import com.chainstore.auth.model.CustomerAddress;
import com.chainstore.auth.service.CustomerAddressService;
import com.chainstore.auth.service.CustomerService;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.region.RegionService;
import com.chainstore.common.region.RegionService.RegionPath;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 收货地址。地址属于顾客（平台级），所有读写都带 {@code customer_id = 当前顾客} 条件；
 * 别人的地址一律按"不存在"处理。
 *
 * <p>写操作先锁住顾客行（{@link CustomerMapper#lockById}），同一顾客的地址修改串行执行，
 * 所以"默认地址最多一个"和数量上限在并发下也成立。
 */
@Service
public class CustomerAddressServiceImpl implements CustomerAddressService {

    private final CustomerAddressMapper mapper;
    private final CustomerMapper customers;
    private final CustomerService customerService;
    private final RegionService regions;
    private final Clock clock;

    public CustomerAddressServiceImpl(CustomerAddressMapper mapper, CustomerMapper customers,
            CustomerService customerService, RegionService regions, Clock clock) {
        this.mapper = mapper;
        this.customers = customers;
        this.customerService = customerService;
        this.regions = regions;
        this.clock = clock;
    }

    @Override
    public List<CustomerAddressRspDTO> list(long customerId) {
        customerService.requireActive(customerId);
        return mapper.selectByCustomerId(customerId).stream().map(this::view).toList();
    }

    @Override
    @Transactional
    public CustomerAddressRspDTO create(long customerId, CustomerAddressReqDTO request) {
        lockCustomer(customerId);
        RegionPath path = resolveRegion(request);
        long count = mapper.countByCustomerId(customerId);
        if (count >= MAX_ADDRESSES) {
            throw new BizException(AuthErrorCode.ADDRESS_LIMIT_EXCEEDED, MAX_ADDRESSES);
        }
        // 第一个地址自动成为默认地址
        boolean asDefault = Boolean.TRUE.equals(request.getIsDefault()) || count == 0;
        if (asDefault) {
            clearDefault(customerId);
        }
        CustomerAddress address = new CustomerAddress();
        address.setCustomerId(customerId);
        address.setReceiverName(request.getReceiverName().trim());
        address.setReceiverPhone(request.getReceiverPhone());
        address.setProvinceCode(path.province().code());
        address.setCityCode(path.city().code());
        address.setDistrictCode(path.district() == null ? null : path.district().code());
        address.setDetail(request.getDetail().trim());
        address.setIsDefault(asDefault);
        mapper.insert(address);
        return CustomerAddressConvert.toAddress(address, path);
    }

    @Override
    @Transactional
    public CustomerAddressRspDTO update(long customerId, long addressId, CustomerAddressReqDTO request) {
        lockCustomer(customerId);
        requireOwned(customerId, addressId);
        RegionPath path = resolveRegion(request);
        boolean asDefault = Boolean.TRUE.equals(request.getIsDefault());
        if (asDefault) {
            clearDefault(customerId);
        }
        // 整体更新：district_code 可能要改回 NULL，所以逐列 set
        mapper.updateOwned(addressId, customerId, request.getReceiverName().trim(), request.getReceiverPhone(),
                path.province().code(), path.city().code(), path.district() == null ? null : path.district().code(),
                request.getDetail().trim(), asDefault, LocalDateTime.now(clock), customerId);
        return view(requireOwned(customerId, addressId));
    }

    @Override
    @Transactional
    public void delete(long customerId, long addressId) {
        lockCustomer(customerId);
        int deleted = mapper.softDeleteOwned(addressId, customerId, LocalDateTime.now(clock), customerId);
        if (deleted == 0) {
            throw new BizException(AuthErrorCode.ADDRESS_NOT_FOUND);
        }
    }

    @Override
    @Transactional
    public CustomerAddressRspDTO setDefault(long customerId, long addressId) {
        lockCustomer(customerId);
        requireOwned(customerId, addressId);
        clearDefault(customerId);
        mapper.markDefault(addressId, customerId, LocalDateTime.now(clock), customerId);
        return view(requireOwned(customerId, addressId));
    }

    /** 账号不存在或已停用时按登录失效处理（401）。 */
    private void lockCustomer(long customerId) {
        if (customers.lockById(customerId) == null) {
            throw new BizException(CommonErrorCode.UNAUTHORIZED);
        }
    }

    private CustomerAddress requireOwned(long customerId, long addressId) {
        CustomerAddress address = mapper.selectByIdAndCustomerId(addressId, customerId);
        if (address == null) {
            // 别人的地址在这里同样是"不存在"
            throw new BizException(AuthErrorCode.ADDRESS_NOT_FOUND);
        }
        return address;
    }

    private void clearDefault(long customerId) {
        mapper.clearDefault(customerId, LocalDateTime.now(clock), customerId);
    }

    private RegionPath resolveRegion(CustomerAddressReqDTO request) {
        return regions.resolve(request.getProvinceCode(), request.getCityCode(), request.getDistrictCode())
                .orElseThrow(() -> new BizException(AuthErrorCode.REGION_INVALID));
    }

    private CustomerAddressRspDTO view(CustomerAddress address) {
        return CustomerAddressConvert.toAddress(address,
                regions.resolve(address.getProvinceCode(), address.getCityCode(), address.getDistrictCode()).orElse(null));
    }
}
