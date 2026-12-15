package com.chainstore.auth.dto;

import com.chainstore.auth.api.StaffRole;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 商户后台会话：某个商户的 token。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MerchantSessionRspDTO {

    @Schema(description = "商户 token：Authorization: Bearer <token>")
    private String token;
    private LocalDateTime expiresAt;
    private Long merchantId;
    private StaffRole role;
    private boolean passwordSet;
}