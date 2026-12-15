package com.chainstore.app.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.common.sms.SmsSender;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** 用内存里的假短信通道代替短信模拟服务：记录发出去的短信，测试从里面取验证码。用 {@code @Import} 引入。 */
@TestConfiguration(proxyBeanMethods = false)
public class RecordingSmsConfig {

    public static final class Recorder implements SmsSender {

        public record Sent(String phone, String templateCode, Map<String, String> params) {
        }

        private final List<Sent> sent = new CopyOnWriteArrayList<>();

        @Override
        public String provider() {
            return "MOCK";
        }

        @Override
        public String send(String phone, String templateCode, Map<String, String> params) {
            sent.add(new Sent(phone, templateCode, Map.copyOf(params)));
            return "test-" + sent.size();
        }

        public List<Sent> to(String phone) {
            return sent.stream().filter(s -> s.phone().equals(phone)).toList();
        }

        /** 最近一次发给这个手机号的验证码。 */
        public String lastCode(String phone) {
            List<Sent> messages = to(phone);
            assertThat(messages).as("发给 " + phone + " 的短信").isNotEmpty();
            return messages.getLast().params().get("code");
        }
    }

    @Bean
    @Primary
    Recorder recordingSmsSender() {
        return new Recorder();
    }
}
