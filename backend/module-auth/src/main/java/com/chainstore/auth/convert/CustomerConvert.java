package com.chainstore.auth.convert;

import com.chainstore.auth.api.dto.CustomerBriefDTO;
import com.chainstore.auth.dto.CustomerRspDTO;
import com.chainstore.auth.model.Customer;

/** 顾客 model / dto 之间的转换。 */
public final class CustomerConvert {

    private CustomerConvert() {
    }

    public static CustomerRspDTO toCustomer(Customer customer) {
        return new CustomerRspDTO(customer.getId(), maskPhone(customer.getPhone()), customer.getNickname(),
                customer.getAvatarKey());
    }

    public static CustomerBriefDTO toBrief(Customer customer) {
        return new CustomerBriefDTO(customer.getId(), maskPhone(customer.getPhone()), customer.getNickname());
    }

    /** 138****8000：保留前 3 后 4。 */
    public static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return "****";
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
