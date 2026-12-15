package com.chainstore.common.autoconfigure;

import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.json.ApiJacksonModule;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Clock;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;

/** 时钟、雪花 ID、JSON 约定。 */
@AutoConfiguration(before = JacksonAutoConfiguration.class)
public class CommonCoreAutoConfiguration {

    /** 业务时区的时钟。取当前时间一律注入它，不要直接 {@code LocalDateTime.now()}，这样测试可以替换。 */
    @Bean
    @ConditionalOnMissingBean
    public Clock clock(@Value("${chainstore.time-zone:Asia/Shanghai}") String zone) {
        return Clock.system(ZoneId.of(zone));
    }

    @Bean
    @ConditionalOnMissingBean
    public SnowflakeIdGenerator snowflakeIdGenerator(@Value("${chainstore.id.worker-id:0}") int workerId) {
        return new SnowflakeIdGenerator(workerId);
    }

    /** api-conventions 第 5 节：Long 转字符串、时间带时区、null 字段不省略。 */
    @Bean
    public JsonMapperBuilderCustomizer apiJsonConventions(@Value("${chainstore.time-zone:Asia/Shanghai}") String zone) {
        return builder -> builder
                .addModule(new ApiJacksonModule(ZoneId.of(zone)))
                .changeDefaultPropertyInclusion(v -> JsonInclude.Value.construct(
                        JsonInclude.Include.ALWAYS, JsonInclude.Include.ALWAYS));
    }
}
