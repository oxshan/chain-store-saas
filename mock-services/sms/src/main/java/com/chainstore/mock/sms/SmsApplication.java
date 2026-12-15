package com.chainstore.mock.sms;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 短信模拟 + 验证码查看页。目前只是可运行的空骨架，待实现的接口见本目录 README。 */
@SpringBootApplication
public class SmsApplication {

    public static void main(String[] args) {
        SpringApplication.run(SmsApplication.class, args);
    }
}
