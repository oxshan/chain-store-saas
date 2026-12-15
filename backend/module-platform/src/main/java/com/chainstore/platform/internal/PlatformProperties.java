package com.chainstore.platform.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 平台模块配置。
 *
 * @param bootstrapAdmin 初始平台管理员：启动时如果这个账号不存在就创建。账号、密码只从环境变量读，没有默认值
 */
@ConfigurationProperties("chainstore.platform")
public record PlatformProperties(BootstrapAdmin bootstrapAdmin) {

    public record BootstrapAdmin(String username, String password) {
    }
}
