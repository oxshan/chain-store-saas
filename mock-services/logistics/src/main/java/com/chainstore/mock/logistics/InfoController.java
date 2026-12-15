package com.chainstore.mock.logistics;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 骨架阶段的占位首页：说明这是哪个服务。业务功能实现后这里换成真正的页面。 */
@RestController
public class InfoController {

    @GetMapping("/")
    public Map<String, String> info() {
        return Map.of(
                "service", "mock-logistics",
                "description", "物流模拟（仿快递 100 实时查询与订阅推送）",
                "status", "skeleton",
                "health", "/actuator/health");
    }
}
