package com.chainstore.auth.convert;

import com.chainstore.auth.api.dto.CustomerAddressSnapshotDTO;
import com.chainstore.auth.dto.CustomerAddressRspDTO;
import com.chainstore.auth.model.CustomerAddress;
import com.chainstore.common.region.RegionService.RegionPath;

/** 收货地址 model / dto 之间的转换。 */
public final class CustomerAddressConvert {

    private CustomerAddressConvert() {
    }

    public static CustomerAddressRspDTO toAddress(CustomerAddress address, RegionPath regions) {
        return new CustomerAddressRspDTO(
                address.getId(),
                address.getReceiverName(),
                address.getReceiverPhone(),
                address.getProvinceCode(),
                regions == null ? null : regions.province().name(),
                address.getCityCode(),
                regions == null ? null : regions.city().name(),
                address.getDistrictCode(),
                regions == null || regions.district() == null ? null : regions.district().name(),
                address.getDetail(),
                Boolean.TRUE.equals(address.getIsDefault()));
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
