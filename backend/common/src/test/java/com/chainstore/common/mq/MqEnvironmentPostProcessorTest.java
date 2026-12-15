package com.chainstore.common.mq;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class MqEnvironmentPostProcessorTest {

    private final MqEnvironmentPostProcessor processor = new MqEnvironmentPostProcessor();

    @Test
    void blankEndpointsLeaveRocketMqKeysUndefined() {
        MockEnvironment environment = new MockEnvironment().withProperty("chainstore.mq.endpoints", " ");

        processor.postProcessEnvironment(environment, null);

        assertThat(environment.containsProperty("rocketmq.producer.endpoints")).isFalse();
        assertThat(environment.containsProperty("chainstore.mq.enabled")).isFalse();
    }

    @Test
    void missingEndpointsLeaveRocketMqKeysUndefined() {
        MockEnvironment environment = new MockEnvironment();

        processor.postProcessEnvironment(environment, null);

        assertThat(environment.containsProperty("rocketmq.push-consumer.endpoints")).isFalse();
    }

    @Test
    void endpointsAreExpandedToTheStarterKeys() {
        MockEnvironment environment = new MockEnvironment().withProperty("chainstore.mq.endpoints", " rocketmq:8081 ");

        processor.postProcessEnvironment(environment, null);

        assertThat(environment.getProperty("rocketmq.producer.endpoints")).isEqualTo("rocketmq:8081");
        assertThat(environment.getProperty("rocketmq.push-consumer.endpoints")).isEqualTo("rocketmq:8081");
        assertThat(environment.getProperty("chainstore.mq.enabled")).isEqualTo("true");
    }
}
