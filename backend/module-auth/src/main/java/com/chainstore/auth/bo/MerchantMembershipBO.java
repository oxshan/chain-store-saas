package com.chainstore.auth.bo;

import com.chainstore.auth.dto.MerchantOptionRspDTO;
import com.chainstore.auth.model.MerchantStaff;
import lombok.AllArgsConstructor;
import lombok.Data;

/** 账号在某个商户里的员工身份，以及展示给前端的商户选项（含能否进入）。 */
@Data
@AllArgsConstructor
public class MerchantMembershipBO {

    private MerchantStaff staff;
    private MerchantOptionRspDTO option;
}
