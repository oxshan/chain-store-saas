package com.chainstore.auth.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.auth.api.AuthErrorCode;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class CustomerDtoPatternsTest {

    @Test
    void phonePatternAcceptsMainlandMobileNumbersOnly() {
        assertThat("13800138000").matches(CustomerDtoPatterns.PHONE);
        assertThat("19999999999").matches(CustomerDtoPatterns.PHONE);
        assertThat("12800138000").doesNotMatch(CustomerDtoPatterns.PHONE);
        assertThat("1380013800").doesNotMatch(CustomerDtoPatterns.PHONE);
        assertThat("138001380000").doesNotMatch(CustomerDtoPatterns.PHONE);
        assertThat("+8613800138000").doesNotMatch(CustomerDtoPatterns.PHONE);
        assertThat("13800138000\n").doesNotMatch(CustomerDtoPatterns.PHONE);
    }

    @Test
    void errorCodesAreSixDigitsInModule12AndUnique() {
        assertThat(Arrays.stream(AuthErrorCode.values()).map(AuthErrorCode::code))
                .doesNotHaveDuplicates()
                .allMatch(code -> code >= 120000 && code <= 129999);
        assertThat(Arrays.stream(AuthErrorCode.values())).allMatch(code -> code.httpStatus() == 200);
    }

    @Test
    void addressDtoPreservesIsDefaultJsonPropertyName() {
        JsonMapper mapper = JsonMapper.builder().build();
        CustomerAddressRspDTO rsp = new CustomerAddressRspDTO(1L, "林知夏", "13800138000",
                "310000", "上海市", "310100", "市辖区", "310106", "静安区", "南京西路 1 号", true);

        String serialized = mapper.writeValueAsString(rsp);
        assertThat(serialized).contains("\"isDefault\":true").doesNotContain("\"default\":");

        CustomerAddressReqDTO req = mapper.readValue("{\"isDefault\":true}", CustomerAddressReqDTO.class);
        assertThat(req.getIsDefault()).isTrue();
    }
}
