package com.chainstore.mock.wechatpay;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 微信支付服务商接口模拟 + 模拟收银台。目前只是可运行的空骨架，待实现的接口见本目录 README。 */
@SpringBootApplication
public class WechatPayApplication {

    public static void main(String[] args) {
        SpringApplication.run(WechatPayApplication.class, args);
    }
}
