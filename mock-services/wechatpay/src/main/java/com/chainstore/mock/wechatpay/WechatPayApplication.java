package com.chainstore.mock.wechatpay;

import com.chainstore.mock.wechatpay.config.WechatPayProperties;
import java.time.Clock;
import java.time.ZoneId;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 微信支付 APIv3 服务商接口模拟 + 模拟收银台 + 查看页。接口见本目录 README。 */
@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(WechatPayProperties.class)
@MapperScan("com.chainstore.mock.wechatpay.mapper")
public class WechatPayApplication {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    public static void main(String[] args) {
        SpringApplication.run(WechatPayApplication.class, args);
    }

    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.system(ZONE);
    }
}
