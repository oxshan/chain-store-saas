package com.chainstore.order.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.SqlCommandType;
import org.junit.jupiter.api.Test;

class OrderMapperTest {

    private static final List<Class<?>> MAPPERS = List.of(
            OrderMapper.class, OrderAddressMapper.class, OrderOperateLogMapper.class);

    @Test
    void onlyLevelSpecificMethodsAndStatementsExist() throws IOException {
        var configuration = new MybatisConfiguration();
        for (Class<?> mapper : MAPPERS) {
            String resource = "mapper/order/" + mapper.getSimpleName() + ".xml";
            try (var stream = Resources.getResourceAsStream(resource)) {
                new XMLMapperBuilder(stream, configuration, resource, configuration.getSqlFragments()).parse();
            }
            String namespace = mapper.getName() + ".";
            List<String> methods = Arrays.stream(mapper.getMethods()).map(Method::getName).toList();
            assertThat(methods).isNotEmpty();
            assertThat(configuration.getMappedStatementNames().stream()
                    .filter(name -> name.startsWith(namespace)).map(name -> name.substring(namespace.length())))
                    .containsExactlyInAnyOrderElementsOf(methods);
            for (String method : methods) {
                var statement = configuration.getMappedStatement(namespace + method);
                String sql = statement.getBoundSql(null).getSql().replaceAll("\\s+", " ");
                var signature = Pattern.compile("(insert|select|update)(Pay|Shop|Item).*").matcher(method);
                assertThat(signature.matches()).as(method).isTrue();
                String level = signature.group(2).toUpperCase(Locale.ROOT);
                assertThat(sql).as(method).contains("'" + level + "'");
                if (statement.getSqlCommandType() == SqlCommandType.UPDATE) {
                    assertThat(sql).as(method).contains("WHERE level = '" + level + "'", "version = ?");
                }
                var aliases = Pattern.compile("(?:FROM|JOIN) ord_order (\\w+)").matcher(sql);
                while (aliases.find()) {
                    assertThat(sql).as(method).containsPattern(aliases.group(1) + "\\.level = '(PAY|SHOP|ITEM)'");
                }
            }
        }
    }
}
