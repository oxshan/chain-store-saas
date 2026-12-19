package com.chainstore.platform.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 平台管理员基本信息响应。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlatformAdminRspDTO {

    private Long id;
    private String username;
    private String name;
}
