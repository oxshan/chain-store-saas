package com.chainstore.app.demo.controller;

import com.chainstore.common.security.LoginUser;
import com.chainstore.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.time.OffsetDateTime;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 平台端、C 端各一个最简单的示例接口，让三个文档分组都有内容。 */
@Tag(name = "示例")
@RestController
public class DemoPingController {

    private final Clock clock;

    public DemoPingController(Clock clock) {
        this.clock = clock;
    }

    public record Pong(String realm, Long userId, String shopCode, OffsetDateTime serverTime) {
    }

    @Operation(summary = "平台端连通性（需要平台 token）")
    @GetMapping("/api/platform/v1/demo/ping")
    public ApiResponse<Pong> platform(@AuthenticationPrincipal LoginUser user) {
        return ApiResponse.ok(new Pong("PLATFORM", user.userId(), null, OffsetDateTime.now(clock)));
    }

    @Operation(summary = "C 端连通性（免登录）")
    @GetMapping("/api/mall/v1/{shopCode}/demo/ping")
    public ApiResponse<Pong> mall(@PathVariable String shopCode, @AuthenticationPrincipal LoginUser user) {
        return ApiResponse.ok(new Pong("CUSTOMER", user == null ? null : user.userId(), shopCode, OffsetDateTime.now(clock)));
    }
}
