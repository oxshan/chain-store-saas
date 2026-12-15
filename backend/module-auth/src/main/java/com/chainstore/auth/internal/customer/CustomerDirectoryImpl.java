package com.chainstore.auth.internal.customer;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.chainstore.auth.api.CustomerDirectory;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
class CustomerDirectoryImpl implements CustomerDirectory {

    private final CustomerMapper mapper;

    CustomerDirectoryImpl(CustomerMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<Long> findIdsByPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return List.of();
        }
        return mapper.selectList(Wrappers.<Customer>lambdaQuery().select(Customer::getId).eq(Customer::getPhone, phone))
                .stream().map(Customer::getId).toList();
    }

    @Override
    public List<Long> findIdsByPhoneSuffix(String last4) {
        if (last4 == null || !last4.matches("\\d{4}")) {
            return List.of();
        }
        return mapper.selectList(Wrappers.<Customer>lambdaQuery().select(Customer::getId)
                        .likeLeft(Customer::getPhone, last4)
                        .orderByAsc(Customer::getId)
                        .last("LIMIT " + MAX_SUFFIX_MATCHES))
                .stream().map(Customer::getId).toList();
    }

    @Override
    public Map<Long, CustomerBrief> findBriefs(Collection<Long> customerIds) {
        if (customerIds == null || customerIds.isEmpty()) {
            return Map.of();
        }
        return mapper.selectList(Wrappers.<Customer>lambdaQuery()
                        .select(Customer::getId, Customer::getPhone, Customer::getNickname)
                        .in(Customer::getId, customerIds))
                .stream()
                .map(c -> new CustomerBrief(c.getId(), CustomerDtos.maskPhone(c.getPhone()), c.getNickname()))
                .collect(Collectors.toMap(CustomerBrief::id, Function.identity()));
    }
}
