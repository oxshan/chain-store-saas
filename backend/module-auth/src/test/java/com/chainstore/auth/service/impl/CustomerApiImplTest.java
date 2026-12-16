package com.chainstore.auth.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.chainstore.auth.api.dto.CustomerAddressSnapshotDTO;
import com.chainstore.auth.internal.customer.Customer;
import com.chainstore.auth.internal.customer.CustomerAddress;
import com.chainstore.auth.internal.customer.CustomerAddressMapper;
import com.chainstore.auth.internal.customer.CustomerMapper;
import com.chainstore.common.region.Region;
import com.chainstore.common.region.RegionService;
import com.chainstore.common.region.RegionService.RegionPath;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CustomerApiImplTest {

    private final CustomerMapper customers = mock(CustomerMapper.class);
    private final CustomerAddressMapper addresses = mock(CustomerAddressMapper.class);
    private final RegionService regions = mock(RegionService.class);
    private final CustomerApiImpl api = new CustomerApiImpl(customers, addresses, regions);

    @Test
    void missingAddressStopsBeforeRegionLookup() {
        assertThat(api.findAddressSnapshot(12L, 34L)).isEmpty();
        verify(addresses).selectOwnedAddress(12L, 34L);
        verifyNoMoreInteractions(addresses);
        verifyNoInteractions(customers, regions);
    }

    @Test
    void leafCityHasNoDistrictAndSnapshotTextDoesNotExposePersonalData() {
        CustomerAddress address = new CustomerAddress();
        address.setReceiverName("收货人");
        address.setReceiverPhone("13800138000");
        address.setProvinceCode("440000");
        address.setCityCode("441900");
        address.setDetail("松山湖大道 1 号");
        when(addresses.selectOwnedAddress(12L, 34L)).thenReturn(address);
        Region province = new Region("440000", "0", "广东省", Region.LEVEL_PROVINCE, false);
        Region city = new Region("441900", "440000", "东莞市", Region.LEVEL_CITY, true);
        when(regions.resolve("440000", "441900", null)).thenReturn(Optional.of(new RegionPath(province, city, null)));

        CustomerAddressSnapshotDTO snapshot = api.findAddressSnapshot(12L, 34L).orElseThrow();

        assertThat(snapshot.getCity()).isEqualTo("东莞市");
        assertThat(snapshot.getDistrictCode()).isNull();
        assertThat(snapshot.getDistrict()).isNull();
        assertThat(snapshot.toString()).doesNotContain("收货人", "13800138000", "广东省", "东莞市", "松山湖大道 1 号");
        verify(addresses).selectOwnedAddress(12L, 34L);
        verifyNoMoreInteractions(addresses);
        verifyNoInteractions(customers);
    }

    @Test
    void invalidRegionCannotProduceAPartialSnapshot() {
        CustomerAddress address = new CustomerAddress();
        address.setProvinceCode("310000");
        address.setCityCode("441900");
        when(addresses.selectOwnedAddress(12L, 34L)).thenReturn(address);
        when(regions.resolve("310000", "441900", null)).thenReturn(Optional.empty());

        assertThat(api.findAddressSnapshot(12L, 34L)).isEmpty();
        verify(regions).resolve("310000", "441900", null);
    }

    @Test
    void findNotificationPhoneReturnsTrimmedPhoneForActiveCustomer() {
        Customer customer = new Customer();
        customer.setId(88L);
        customer.setPhone(" 13800138000 ");
        when(customers.selectBriefsByIds(List.of(88L))).thenReturn(List.of(customer));

        assertThat(api.findNotificationPhone(88L)).contains("13800138000");
        assertThat(api.findNotificationPhone(0L)).isEmpty();
        assertThat(api.findNotificationPhone(-1L)).isEmpty();
    }

    @Test
    void findNotificationPhoneReturnsEmptyWhenMissingOrBlank() {
        Customer blank = new Customer();
        blank.setId(89L);
        blank.setPhone("   ");
        when(customers.selectBriefsByIds(List.of(89L))).thenReturn(List.of(blank));
        when(customers.selectBriefsByIds(List.of(90L))).thenReturn(List.of());

        assertThat(api.findNotificationPhone(89L)).isEmpty();
        assertThat(api.findNotificationPhone(90L)).isEmpty();
    }
}
