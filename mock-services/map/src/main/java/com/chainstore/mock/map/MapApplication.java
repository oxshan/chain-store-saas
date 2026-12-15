package com.chainstore.mock.map;

import com.chainstore.mock.map.config.MapProperties;
import java.time.Clock;
import java.time.ZoneId;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** 地图模拟（仿高德 Web 服务 API v3）+ 调用记录与测试 POI 管理页。接口见本目录 README。 */
@SpringBootApplication
@EnableConfigurationProperties(MapProperties.class)
@MapperScan("com.chainstore.mock.map.mapper")
public class MapApplication {

    public static void main(String[] args) {
        SpringApplication.run(MapApplication.class, args);
    }

    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.system(ZoneId.of("Asia/Shanghai"));
    }
}
