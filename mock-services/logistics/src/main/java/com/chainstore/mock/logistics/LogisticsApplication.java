package com.chainstore.mock.logistics;

import com.chainstore.mock.logistics.config.LogisticsProperties;
import java.time.Clock;
import java.time.ZoneId;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** 物流模拟（仿快递 100 实时查询与订阅推送）+ 运单状态推进页。接口见本目录 README。 */
@SpringBootApplication
@EnableConfigurationProperties(LogisticsProperties.class)
@MapperScan("com.chainstore.mock.logistics.mapper")
public class LogisticsApplication {

    public static void main(String[] args) {
        SpringApplication.run(LogisticsApplication.class, args);
    }

    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.system(ZoneId.of("Asia/Shanghai"));
    }
}
