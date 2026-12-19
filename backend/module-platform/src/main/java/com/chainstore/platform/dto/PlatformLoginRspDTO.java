package com.chainstore.platform.dto;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 平台管理员登录响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlatformLoginRspDTO {

    /** 平台 token，放在请求头 {@code Authorization: Bearer <token>}。 */
    private String token;
    /** token 过期时间。 */
    private LocalDateTime expiresAt;
    private PlatformAdminRspDTO admin;
}
