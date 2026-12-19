package com.chainstore.auth.service.impl;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.auth.api.dto.CustomerAddressSnapshotDTO;
import com.chainstore.auth.api.dto.CustomerBriefDTO;
import com.chainstore.auth.convert.CustomerAddressConvert;
import com.chainstore.auth.convert.CustomerConvert;
import com.chainstore.auth.mapper.CustomerAddressMapper;
import com.chainstore.auth.mapper.CustomerMapper;
import com.chainstore.auth.model.CustomerAddress;
import com.chainstore.common.region.RegionService;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** {@link CustomerApi} 的实现。SQL 在 {@code resources/mapper/auth/}。 */
@Service
public class CustomerApiImpl implements CustomerApi {

    private final CustomerMapper mapper;
    private final CustomerAddressMapper addresses;
    private final RegionService regions;

    public CustomerApiImpl(CustomerMapper mapper, CustomerAddressMapper addresses, RegionService regions) {
        this.mapper = mapper;
        this.addresses = addresses;
        this.regions = regions;
    }

    @Override
    public List<Long> findIdsByPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return List.of();
        }
        return mapper.selectIdsByPhone(phone);
    }

    @Override
    public Map<Long, CustomerBriefDTO> findBriefs(Collection<Long> customerIds) {
        if (customerIds == null || customerIds.isEmpty()) {
            return Map.of();
        }
        return mapper.selectBriefsByIds(customerIds).stream()
                .map(CustomerConvert::toBrief)
                .collect(Collectors.toMap(CustomerBriefDTO::getId, Function.identity()));
    }

    @Override
    public Optional<CustomerAddressSnapshotDTO> findAddressSnapshot(long customerId, long addressId) {
        CustomerAddress address = addresses.selectOwnedAddress(customerId, addressId);
        if (address == null) {
            return Optional.empty();
        }
        return regions.resolve(address.getProvinceCode(), address.getCityCode(), address.getDistrictCode())
                .map(path -> CustomerAddressConvert.snapshot(address, path));
    }

    @Override
    public Optional<String> findNotificationPhone(long customerId) {
        if (customerId <= 0) {
            return Optional.empty();
        }
        return mapper.selectBriefsByIds(List.of(customerId)).stream()
                .map(c -> c.getPhone() == null ? null : c.getPhone().trim())
                .filter(phone -> phone != null && !phone.isBlank())
                .findFirst();
    }
}
