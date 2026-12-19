package com.chainstore.platform.service;

import com.chainstore.platform.dto.PlatformLoginReqDTO;
import com.chainstore.platform.dto.PlatformLoginRspDTO;

/** 平台管理员认证服务。 */
public interface AdminAuthService {

    /** 平台管理员账号密码登录。 */
    PlatformLoginRspDTO login(PlatformLoginReqDTO request);
}
