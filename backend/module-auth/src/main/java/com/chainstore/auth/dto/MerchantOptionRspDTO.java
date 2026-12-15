package com.chainstore.auth.dto;

import com.chainstore.auth.api.StaffRole;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 账号所属的一个商户（登录时选择、顶部切换）。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MerchantOptionRspDTO {

    private Long merchantId;
    private String shopCode;
    private String name;
    private StaffRole role;
    @Schema(description = "是否可进入")
    private boolean selectable;
    @Schema(description = "不可进入的原因；可进入时为 null")
    private String reason;
    @Schema(description = "套餐是否已到期（到期仍可登录，提示续期）")
    private boolean planExpired;
}