package com.chainstore.auth.internal.customer;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.auth.api.AuthErrorCode;
import com.chainstore.auth.internal.customer.CustomerDtos.AddressRequest;
import com.chainstore.auth.internal.customer.CustomerDtos.AddressView;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.region.RegionService;
import com.chainstore.common.region.RegionService.RegionPath;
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
public class CustomerAddressService {

    /** 每个顾客最多保存的地址数 */
    static final int MAX_ADDRESSES = 20;

    private final CustomerAddressMapper mapper;
    private final CustomerMapper customers;
    private final CustomerService customerService;
    private final RegionService regions;

    public CustomerAddressService(CustomerAddressMapper mapper, CustomerMapper customers, CustomerService customerService,
            RegionService regions) {
        this.mapper = mapper;
        this.customers = customers;
        this.customerService = customerService;
        this.regions = regions;
    }

    /** 默认地址在最前，其余按创建先后倒序。 */
    public List<AddressView> list(long customerId) {
        customerService.requireActive(customerId);
        return mapper.selectList(Wrappers.<CustomerAddress>lambdaQuery()
                        .eq(CustomerAddress::getCustomerId, customerId)
                        .orderByDesc(CustomerAddress::getIsDefault)
                        .orderByDesc(CustomerAddress::getId))
                .stream().map(this::view).toList();
    }

    @Transactional
    public AddressView create(long customerId, AddressRequest request) {
        lockCustomer(customerId);
        RegionPath path = resolveRegion(request);
        long count = mapper.selectCount(Wrappers.<CustomerAddress>lambdaQuery().eq(CustomerAddress::getCustomerId, customerId));
        if (count >= MAX_ADDRESSES) {
            throw new BizException(AuthErrorCode.ADDRESS_LIMIT_EXCEEDED, MAX_ADDRESSES);
        }
        // 第一个地址自动成为默认地址
        boolean asDefault = Boolean.TRUE.equals(request.isDefault()) || count == 0;
        if (asDefault) {
            clearDefault(customerId);
        }
        CustomerAddress address = new CustomerAddress();
        address.setCustomerId(customerId);
        address.setReceiverName(request.receiverName().trim());
        address.setReceiverPhone(request.receiverPhone());
        address.setProvinceCode(path.province().code());
        address.setCityCode(path.city().code());
        address.setDistrictCode(path.district() == null ? null : path.district().code());
        address.setDetail(request.detail().trim());
        address.setIsDefault(asDefault);
        mapper.insert(address);
        return AddressView.of(address, path);
    }

    @Transactional
    public AddressView update(long customerId, long addressId, AddressRequest request) {
        lockCustomer(customerId);
        requireOwned(customerId, addressId);
        RegionPath path = resolveRegion(request);
        boolean asDefault = Boolean.TRUE.equals(request.isDefault());
        if (asDefault) {
            clearDefault(customerId);
        }
        // 整体更新：district_code 可能要改回 NULL，所以逐列 set
        mapper.update(new CustomerAddress(), Wrappers.<CustomerAddress>lambdaUpdate()
                .eq(CustomerAddress::getId, addressId)
                .eq(CustomerAddress::getCustomerId, customerId)
                .set(CustomerAddress::getReceiverName, request.receiverName().trim())
                .set(CustomerAddress::getReceiverPhone, request.receiverPhone())
                .set(CustomerAddress::getProvinceCode, path.province().code())
                .set(CustomerAddress::getCityCode, path.city().code())
                .set(CustomerAddress::getDistrictCode, path.district() == null ? null : path.district().code())
                .set(CustomerAddress::getDetail, request.detail().trim())
                .set(CustomerAddress::getIsDefault, asDefault));
        return view(requireOwned(customerId, addressId));
    }

    @Transactional
    public void delete(long customerId, long addressId) {
        lockCustomer(customerId);
        int deleted = mapper.delete(Wrappers.<CustomerAddress>lambdaQuery()
                .eq(CustomerAddress::getId, addressId)
                .eq(CustomerAddress::getCustomerId, customerId));
        if (deleted == 0) {
            throw new BizException(AuthErrorCode.ADDRESS_NOT_FOUND);
        }
    }

    @Transactional
    public AddressView setDefault(long customerId, long addressId) {
        lockCustomer(customerId);
        requireOwned(customerId, addressId);
        clearDefault(customerId);
        mapper.update(new CustomerAddress(), Wrappers.<CustomerAddress>lambdaUpdate()
                .eq(CustomerAddress::getId, addressId)
                .eq(CustomerAddress::getCustomerId, customerId)
                .set(CustomerAddress::getIsDefault, true));
        return view(requireOwned(customerId, addressId));
    }

    /** 账号不存在或已停用时按登录失效处理（401）。 */
    private void lockCustomer(long customerId) {
        if (customers.lockById(customerId) == null) {
            throw new BizException(CommonErrorCode.UNAUTHORIZED);
        }
    }

    private CustomerAddress requireOwned(long customerId, long addressId) {
        CustomerAddress address = mapper.selectOne(Wrappers.<CustomerAddress>lambdaQuery()
                .eq(CustomerAddress::getId, addressId)
                .eq(CustomerAddress::getCustomerId, customerId));
        if (address == null) {
            // 别人的地址在这里同样是"不存在"
            throw new BizException(AuthErrorCode.ADDRESS_NOT_FOUND);
        }
        return address;
    }

    private void clearDefault(long customerId) {
        mapper.update(new CustomerAddress(), Wrappers.<CustomerAddress>lambdaUpdate()
                .eq(CustomerAddress::getCustomerId, customerId)
                .eq(CustomerAddress::getIsDefault, true)
                .set(CustomerAddress::getIsDefault, false));
    }

    private RegionPath resolveRegion(AddressRequest request) {
        return regions.resolve(request.provinceCode(), request.cityCode(), request.districtCode())
                .orElseThrow(() -> new BizException(AuthErrorCode.REGION_INVALID));
    }

    private AddressView view(CustomerAddress address) {
        return AddressView.of(address,
                regions.resolve(address.getProvinceCode(), address.getCityCode(), address.getDistrictCode()).orElse(null));
    }
}
