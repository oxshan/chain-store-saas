package com.chainstore.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Schema(description = "登录第一步的结果。只属于一个可进入的商户时直接带上 session；否则用 ticket 调 select-merchant")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StaffLoginRspDTO {

    @Schema(description = "选择商户用的凭证，10 分钟有效；不能访问其他接口。直接登录时为 null")
    private String ticket;
    @Schema(description = "账号是否已设置密码；false 时前端引导设置密码")
    private boolean passwordSet;
    @Schema(description = "该账号所属的商户")
    private List<MerchantOptionRspDTO> merchants;
    @Schema(description = "只有一个可进入的商户时直接登录，否则为 null")
    private MerchantSessionRspDTO session;
}