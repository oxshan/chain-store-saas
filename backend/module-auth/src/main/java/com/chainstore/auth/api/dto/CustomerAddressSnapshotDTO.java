package com.chainstore.auth.api.dto;

import lombok.Builder;
import lombok.Data;
import lombok.ToString;

@Data
@Builder
@ToString(onlyExplicitlyIncluded = true)
public class CustomerAddressSnapshotDTO {

    private final String name;
    private final String phone;
    private final String provinceCode;
    private final String cityCode;
    private final String districtCode;
    private final String province;
    private final String city;
    private final String district;
    private final String detail;
}
