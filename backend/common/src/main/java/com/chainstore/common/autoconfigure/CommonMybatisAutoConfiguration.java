package com.chainstore.common.autoconfigure;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.core.incrementer.IdentifierGenerator;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import com.chainstore.common.data.AuditMetaObjectHandler;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.tenant.MerchantTenantLineHandler;
import com.chainstore.common.tenant.TenantProperties;
import com.chainstore.common.web.PageQuery;
import java.time.Clock;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** MyBatis-Plus：多租户（商户隔离）、分页、乐观锁、雪花主键、公共列自动填充。 */
@AutoConfiguration(
        after = CommonCoreAutoConfiguration.class,
        beforeName = "com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration")
@ConditionalOnClass(MybatisPlusInterceptor.class)
@EnableConfigurationProperties(TenantProperties.class)
public class CommonMybatisAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public TenantLineHandler merchantTenantLineHandler(TenantProperties properties) {
        return new MerchantTenantLineHandler(properties);
    }

    /** 顺序有要求：多租户必须在分页之前，这样分页的 count 语句也带商户条件。 */
    @Bean
    @ConditionalOnMissingBean
    public MybatisPlusInterceptor mybatisPlusInterceptor(TenantLineHandler tenantLineHandler) {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new TenantLineInnerInterceptor(tenantLineHandler));
        PaginationInnerInterceptor pagination = new PaginationInnerInterceptor(DbType.MYSQL);
        pagination.setMaxLimit((long) PageQuery.MAX_PAGE_SIZE);
        interceptor.addInnerInterceptor(pagination);
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        return interceptor;
    }

    /** {@code @TableId(type = ASSIGN_ID)} 用雪花 ID。 */
    @Bean
    @ConditionalOnMissingBean
    public IdentifierGenerator identifierGenerator(SnowflakeIdGenerator snowflake) {
        return entity -> snowflake.nextId();
    }

    @Bean
    @ConditionalOnMissingBean
    public MetaObjectHandler auditMetaObjectHandler(Clock clock) {
        return new AuditMetaObjectHandler(clock);
    }
}
