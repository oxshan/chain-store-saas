package com.chainstore.auth.api.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 顾客概要（{@link com.chainstore.auth.api.CustomerApi#findBriefs}）。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CustomerBriefDTO {

    private long id;

    /** 脱敏手机号，例如 {@code 138****8000} */
    private String maskedPhone;

    /** 昵称，可为 null */
    private String nickname;
}
