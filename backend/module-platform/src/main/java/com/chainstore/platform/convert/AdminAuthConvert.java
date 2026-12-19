package com.chainstore.platform.convert;

import com.chainstore.platform.dto.PlatformAdminRspDTO;
import com.chainstore.platform.dto.PlatformLoginRspDTO;
import com.chainstore.platform.model.PlatAdmin;
import java.time.LocalDateTime;

/** 平台管理员登录 DTO 转换。 */
public final class AdminAuthConvert {

    private AdminAuthConvert() {
    }

    public static PlatformAdminRspDTO toAdminRsp(PlatAdmin admin) {
        return PlatformAdminRspDTO.builder()
                .id(admin.getId())
                .username(admin.getUsername())
                .name(admin.getName())
                .build();
    }

    public static PlatformLoginRspDTO toLoginRsp(String token, LocalDateTime expiresAt, PlatAdmin admin) {
        return PlatformLoginRspDTO.builder()
                .token(token)
                .expiresAt(expiresAt)
                .admin(toAdminRsp(admin))
                .build();
    }
}
