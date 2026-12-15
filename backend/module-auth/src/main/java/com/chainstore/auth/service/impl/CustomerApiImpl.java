package com.chainstore.auth.service.impl;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.auth.api.dto.CustomerBriefDTO;
import com.chainstore.auth.internal.customer.CustomerMapper;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** {@link CustomerApi} 的实现。SQL 在 {@code resources/mapper/auth/CustomerMapper.xml}。 */
@Service
public class CustomerApiImpl implements CustomerApi {

    private final CustomerMapper mapper;

    public CustomerApiImpl(CustomerMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<Long> findIdsByPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return List.of();
        }
        return mapper.selectIdsByPhone(phone);
    }

    @Override
    public List<Long> findIdsByPhoneSuffix(String last4) {
        if (last4 == null || !last4.matches("\\d{4}")) {
            return List.of();
        }
        return mapper.selectIdsByPhoneSuffix(last4, MAX_SUFFIX_MATCHES);
    }

    @Override
    public Map<Long, CustomerBriefDTO> findBriefs(Collection<Long> customerIds) {
        if (customerIds == null || customerIds.isEmpty()) {
            return Map.of();
        }
        return mapper.selectBriefsByIds(customerIds).stream()
                .map(c -> new CustomerBriefDTO(c.getId(), maskPhone(c.getPhone()), c.getNickname()))
                .collect(Collectors.toMap(CustomerBriefDTO::getId, Function.identity()));
    }

    /** {@code 13988206620} → {@code 139****6620}（与顾客资料接口的脱敏规则一致）。 */
    static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return "****";
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

}
