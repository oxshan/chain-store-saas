package com.chainstore.auth.convert;

import com.chainstore.auth.api.dto.CustomerAddressSnapshotDTO;
import com.chainstore.auth.internal.customer.CustomerAddress;
import com.chainstore.common.region.RegionService.RegionPath;

public final class CustomerAddressConvert {

    private CustomerAddressConvert() {
    }

    public static CustomerAddressSnapshotDTO snapshot(CustomerAddress address, RegionPath path) {
        return CustomerAddressSnapshotDTO.builder()
                .name(address.getReceiverName())
                .phone(address.getReceiverPhone())
                .provinceCode(path.province().code())
                .cityCode(path.city().code())
                .districtCode(path.district() == null ? null : path.district().code())
                .province(path.province().name())
                .city(path.city().name())
                .district(path.district() == null ? null : path.district().name())
                .detail(address.getDetail())
                .build();
    }
}
