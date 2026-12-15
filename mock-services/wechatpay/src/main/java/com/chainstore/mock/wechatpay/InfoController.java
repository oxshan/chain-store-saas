package com.chainstore.mock.wechatpay;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 骨架阶段的占位首页：说明这是哪个服务。业务功能实现后这里换成真正的页面。 */
@RestController
public class InfoController {

    @GetMapping("/")
    public Map<String, String> info() {
        return Map.of(
                "service", "mock-wechatpay",
                "description", "微信支付服务商接口模拟 + 模拟收银台",
                "status", "skeleton",
                "health", "/actuator/health");
    }
}
