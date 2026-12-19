package com.chainstore.app.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/**
 * 多环境配置文件拆分验证（CONVENTIONS.md §1.7）：
 * <ul>
 *   <li>default / dev / prod / test 配置文件均能正常解析且兼容；</li>
 *   <li>prod 默认关闭 Swagger 与微信模拟子商户号、指向真实上游地址、不带模拟服务商号；</li>
 *   <li>default / dev / prod 中所有敏感配置在无环境变量时均为空字符串，不存在硬编码默认密钥。</li>
 * </ul>
 */
class ProfileConfigTest {

    private static final List<String> SENSITIVE_KEYS = List.of(
            "spring.datasource.password",
            "spring.data.redis.password",
            "chainstore.sms.mock.app-secret",
            "chainstore.payment.wechat.api-v3-key",
            "chainstore.payment.wechat.merchant-private-key",
            "chainstore.payment.wechat.merchant-certificate",
            "chainstore.payment.wechat.platform-certificate",
            "chainstore.logistics.kuaidi100.customer",
            "chainstore.logistics.kuaidi100.key",
            "chainstore.logistics.kuaidi100.callback-salt",
            "chainstore.geo.amap.key",
            "chainstore.geo.amap.private-key",
            "chainstore.security.jwt.platform.secret",
            "chainstore.security.jwt.merchant.secret",
            "chainstore.security.jwt.customer.secret",
            "chainstore.platform.bootstrap-admin.username",
            "chainstore.platform.bootstrap-admin.password",
            "chainstore.storage.access-key",
            "chainstore.storage.secret-key");

    private final YamlPropertySourceLoader loader = new YamlPropertySourceLoader();

    private StandardEnvironment loadEnvironment(String profile) throws IOException {
        StandardEnvironment env = new StandardEnvironment() {
            @Override
            protected void customizePropertySources(MutablePropertySources propertySources) {
                // 不读取宿主进程环境变量，保证验证结果纯粹反映 yml 默认值
            }
        };
        if (profile != null) {
            for (PropertySource<?> ps : loader.load(profile, new ClassPathResource("application-" + profile + ".yml"))) {
                env.getPropertySources().addLast(ps);
            }
        }
        for (PropertySource<?> ps : loader.load("default", new ClassPathResource("application.yml"))) {
            env.getPropertySources().addLast(ps);
        }
        return env;
    }

    @Test
    void devProfileEnablesLocalConvenienceDefaultsWithoutDefaultSecrets() throws IOException {
        StandardEnvironment dev = loadEnvironment("dev");

        assertThat(dev.getProperty("spring.application.name")).isEqualTo("chain-store-app");
        assertThat(dev.getProperty("springdoc.swagger-ui.enabled", Boolean.class)).isTrue();
        assertThat(dev.getProperty("springdoc.api-docs.enabled", Boolean.class)).isTrue();
        assertThat(dev.getProperty("chainstore.payment.wechat.mock-sub-merchant", Boolean.class)).isTrue();
        assertThat(dev.getProperty("chainstore.sms.mock.base-url")).isEqualTo("http://localhost:8092");
        assertThat(dev.getProperty("chainstore.payment.wechat.base-url")).isEqualTo("http://localhost:8091");
        assertThat(dev.getProperty("chainstore.logistics.kuaidi100.base-url")).isEqualTo("http://localhost:8093");
        assertThat(dev.getProperty("chainstore.geo.amap.base-url")).isEqualTo("http://localhost:8094");
        assertThat(dev.getProperty("logging.level.com.chainstore")).isEqualTo("DEBUG");

        assertNoDefaultSecrets(dev, "dev");
    }

    @Test
    void prodProfileEnforcesSecurityDefaultsWithoutDefaultSecrets() throws IOException {
        StandardEnvironment prod = loadEnvironment("prod");

        assertThat(prod.getProperty("spring.application.name")).isEqualTo("chain-store-app");
        assertThat(prod.getProperty("springdoc.swagger-ui.enabled", Boolean.class)).isFalse();
        assertThat(prod.getProperty("springdoc.api-docs.enabled", Boolean.class)).isFalse();
        assertThat(prod.getProperty("chainstore.payment.wechat.mock-sub-merchant", Boolean.class)).isFalse();
        assertThat(prod.getProperty("chainstore.payment.wechat.base-url")).isEqualTo("https://api.mch.weixin.qq.com");
        assertThat(prod.getProperty("chainstore.payment.wechat.sp-mchid")).isEmpty();
        assertThat(prod.getProperty("chainstore.payment.wechat.sp-appid")).isEmpty();
        assertThat(prod.getProperty("chainstore.logistics.kuaidi100.base-url")).isEqualTo("https://poll.kuaidi100.com");
        assertThat(prod.getProperty("chainstore.geo.amap.base-url")).isEqualTo("https://restapi.amap.com");
        assertThat(prod.getProperty("logging.level.com.chainstore")).isEqualTo("INFO");
        assertThat(prod.getProperty("logging.level.org.springframework.web")).isEqualTo("WARN");

        assertNoDefaultSecrets(prod, "prod");
    }

    @Test
    void defaultAndTestProfilesLoadCleanly() throws IOException {
        StandardEnvironment defaults = loadEnvironment(null);
        assertThat(defaults.getProperty("spring.application.name")).isEqualTo("chain-store-app");
        assertThat(defaults.getProperty("spring.jackson.time-zone")).isEqualTo("Asia/Shanghai");
        assertThat(defaults.getProperty("spring.threads.virtual.enabled", Boolean.class)).isTrue();
        assertNoDefaultSecrets(defaults, "default");

        StandardEnvironment test = loadEnvironment("test");
        assertThat(test.getProperty("chainstore.outbox.enabled", Boolean.class)).isFalse();
        assertThat(test.getProperty("chainstore.payment.provider")).isEqualTo("none");
        assertThat(test.getProperty("springdoc.api-docs.enabled", Boolean.class)).isTrue();
        assertThat(test.getProperty("chainstore.logistics.kuaidi100.base-url")).isEqualTo("http://localhost:8093");
        assertThat(test.getProperty("chainstore.sms.mock.base-url")).isEqualTo("http://localhost:8092");
    }

    private static void assertNoDefaultSecrets(StandardEnvironment env, String profileName) {
        for (String key : SENSITIVE_KEYS) {
            assertThat(env.getProperty(key))
                    .as("%s profile 的敏感配置 %s 不得包含默认密钥", profileName, key)
                    .isEmpty();
        }
    }
}
