package com.chainstore.common.autoconfigure;

import com.chainstore.common.geo.GeoClient;
import com.chainstore.common.geo.config.GeoProperties;
import com.chainstore.common.geo.impl.AmapGeoClient;
import com.chainstore.common.geo.impl.DisabledGeoClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import tools.jackson.databind.json.JsonMapper;

/** 地图服务：配置了 {@code chainstore.geo.amap.key} 用高德协议的客户端；没配置时用 {@link DisabledGeoClient}（调用时报"地图服务未启用"），不阻塞启动。 */
@AutoConfiguration
@EnableConfigurationProperties(GeoProperties.class)
public class CommonGeoAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(CommonGeoAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean(GeoClient.class)
    public GeoClient geoClient(GeoProperties properties, ObjectProvider<JsonMapper> jsonMapper) {
        if (!properties.amap().enabled()) {
            log.info("没有配置地图服务 Key（AMAP_KEY），地图服务未启用");
            return new DisabledGeoClient();
        }
        return new AmapGeoClient(properties.amap(), jsonMapper.getIfAvailable(() -> JsonMapper.builder().build()));
    }
}
