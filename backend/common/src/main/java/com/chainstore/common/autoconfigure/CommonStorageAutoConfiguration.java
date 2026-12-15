package com.chainstore.common.autoconfigure;

import com.chainstore.common.storage.ObjectStorage;
import com.chainstore.common.storage.S3ObjectStorage;
import com.chainstore.common.storage.StorageProperties;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** 对象存储：配置了 {@code chainstore.storage.access-key} 才启用；没配置时没有 {@link ObjectStorage}，上传类接口返回业务错误。 */
@AutoConfiguration
@EnableConfigurationProperties(StorageProperties.class)
public class CommonStorageAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(ObjectStorage.class)
    @ConditionalOnExpression("!'${chainstore.storage.access-key:}'.isBlank()")
    public S3ObjectStorage objectStorage(StorageProperties properties) {
        return new S3ObjectStorage(properties);
    }
}
