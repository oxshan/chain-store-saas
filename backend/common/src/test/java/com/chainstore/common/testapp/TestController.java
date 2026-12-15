package com.chainstore.common.testapp;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.ErrorCode;
import com.chainstore.common.idempotent.Idempotent;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.web.ApiResponse;
import com.chainstore.common.web.PageQuery;
import com.chainstore.common.web.PageResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TestController {

    public enum TestErrorCode implements ErrorCode {
        STOCK_NOT_ENOUGH(152001, "库存不足：{0}");

        private final int code;
        private final String msg;

        TestErrorCode(int code, String msg) {
            this.code = code;
            this.msg = msg;
        }

        @Override
        public int code() {
            return code;
        }

        @Override
        public String msg() {
            return msg;
        }
    }

    public record Sku(@Min(value = 1, message = "必须大于 0") long price) {
    }

    public record CreateRequest(@NotBlank(message = "不能为空") String title, @NotEmpty @Valid List<Sku> skus, LocalDateTime at) {
    }

    // 这个类会被方法级权限的代理包一层，状态只能通过方法访问（代理对象上的字段是空的）
    private final AtomicInteger executions = new AtomicInteger();
    private volatile CountDownLatch entered = new CountDownLatch(1);
    private volatile CountDownLatch release = new CountDownLatch(0);

    /** 重置计数；{@code block} 为 true 时，幂等接口进入后会一直等到 {@link #unblock()}。 */
    public void reset(boolean block) {
        executions.set(0);
        entered = new CountDownLatch(1);
        release = new CountDownLatch(block ? 1 : 0);
    }

    public int executions() {
        return executions.get();
    }

    public boolean awaitEntered() throws InterruptedException {
        return entered.await(5, java.util.concurrent.TimeUnit.SECONDS);
    }

    public void unblock() {
        release.countDown();
    }

    @GetMapping("/api/merchant/v1/things")
    public ApiResponse<PageResult<String>> page(PageQuery query) {
        return ApiResponse.ok(PageResult.of(List.of("a", "b"), query, 135));
    }

    @GetMapping("/api/merchant/v1/whoami")
    public ApiResponse<Map<String, Object>> whoami(@AuthenticationPrincipal LoginUser user) {
        Map<String, Object> data = new HashMap<>();
        data.put("userId", user.userId());
        data.put("merchantId", MerchantContext.get());
        data.put("claimedMerchantId", null);
        return ApiResponse.ok(data);
    }

    @PostMapping("/api/merchant/v1/things")
    public ApiResponse<CreateRequest> create(@Valid @RequestBody CreateRequest request) {
        return ApiResponse.ok(request);
    }

    @GetMapping("/api/merchant/v1/things/{id}")
    public ApiResponse<Long> get(@PathVariable Long id, @RequestParam(defaultValue = "1") @Min(1) int qty) {
        return ApiResponse.ok(id);
    }

    @GetMapping("/api/merchant/v1/biz-error")
    public ApiResponse<Void> bizError() {
        throw new BizException(TestErrorCode.STOCK_NOT_ENOUGH, "可乐");
    }

    @GetMapping("/api/merchant/v1/crash")
    public ApiResponse<Void> crash() {
        throw new IllegalStateException("SELECT secret FROM t -- 内部细节不应出现在响应里");
    }

    @GetMapping("/api/merchant/v1/owner-only")
    @PreAuthorize("hasRole('OWNER')")
    public ApiResponse<Void> ownerOnly() {
        return ApiResponse.ok();
    }

    @GetMapping("/api/platform/v1/things")
    public ApiResponse<Long> platform() {
        return ApiResponse.ok(MerchantContext.get());
    }

    @GetMapping("/api/mall/v1/{shopCode}/public")
    public ApiResponse<String> mallPublic(@PathVariable String shopCode, @AuthenticationPrincipal LoginUser user) {
        return ApiResponse.ok(shopCode + ":" + (user == null ? "guest" : user.userId()));
    }

    @GetMapping("/api/mall/v1/{shopCode}/mine")
    @PreAuthorize("hasAuthority('REALM_CUSTOMER')")
    public ApiResponse<Long> mallMine(@AuthenticationPrincipal LoginUser user) {
        return ApiResponse.ok(user.userId());
    }

    @PostMapping("/api/callback/v1/echo")
    public ApiResponse<String> callback() {
        return ApiResponse.ok("received");
    }

    @Idempotent
    @PostMapping("/api/merchant/v1/orders")
    public ApiResponse<Integer> createOrder(@RequestParam(defaultValue = "ok") String mode) throws InterruptedException {
        int n = executions.incrementAndGet();
        entered.countDown();
        release.await();
        return switch (mode) {
            case "biz" -> throw new BizException(TestErrorCode.STOCK_NOT_ENOUGH, "可乐");
            case "crash" -> throw new IllegalStateException("boom");
            default -> ApiResponse.ok(n);
        };
    }

    @Idempotent
    @PostMapping("/api/merchant/v1/refunds")
    public ApiResponse<Integer> createRefund() {
        return ApiResponse.ok(executions.incrementAndGet());
    }
}
