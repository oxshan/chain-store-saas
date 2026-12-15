package com.chainstore.app.staff;

import com.chainstore.common.security.RequirePermission;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.web.ApiResponse;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 仅测试：模拟后续功能（会员、营销、门店维度接口）的 Controller，验证权限点注解和门店范围校验。
 * 会员（F8）、营销（F9）模块还没有接口，这里按它们将来的写法声明权限点。
 */
@RestController
@RequestMapping("/api/merchant/v1/test-probe")
class ScopeProbeController {

    @RequirePermission("member:view")
    @GetMapping("/members")
    ApiResponse<String> listMembers() {
        return ApiResponse.ok("members");
    }

    @RequirePermission("member:adjust-points")
    @PostMapping("/members/{memberId}/points")
    ApiResponse<String> adjustPoints(@PathVariable long memberId) {
        return ApiResponse.ok("adjusted");
    }

    @RequirePermission("marketing:view")
    @GetMapping("/coupons")
    ApiResponse<String> listCoupons() {
        return ApiResponse.ok("coupons");
    }

    @RequirePermission("marketing:edit")
    @PostMapping("/coupons")
    ApiResponse<String> createCoupon() {
        return ApiResponse.ok("created");
    }

    @RequirePermission("order:view")
    @GetMapping("/stores/{storeId}/orders")
    ApiResponse<String> storeOrders(@PathVariable long storeId) {
        return ApiResponse.ok("orders of " + storeId);
    }

    @RequirePermission("order:view")
    @GetMapping("/orders")
    ApiResponse<String> orders(@RequestParam(required = false) Long storeId) {
        return ApiResponse.ok(StaffContext.locationScope().map(ids -> "scoped:" + ids.size()).orElse("all"));
    }

    /** 请求体里的门店：业务代码自己调用 StaffContext 校验 */
    @RequirePermission("inventory:edit")
    @PostMapping("/stock-in")
    ApiResponse<String> stockIn(@RequestBody Map<String, Long> body) {
        StaffContext.requireLocation(body.get("storeId"));
        return ApiResponse.ok("ok");
    }
}
