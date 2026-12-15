package com.chainstore.common.tenant;

import java.util.function.Supplier;

/**
 * 当前线程的商户上下文。
 *
 * <p>商户后台请求由认证过滤器从 token 里解析 merchantId 后设置，<b>不接受前端传入</b>；
 * C 端请求由路径里的 shopCode 解析出商户后调用 {@link #callAs}；定时任务、消息消费按消息里的 merchantId 调用 {@link #callAs}。
 * 多租户插件从这里取值，给商户业务表的 SQL 自动加上 {@code merchant_id = ?}。
 *
 * <p>上下文不会自动传到其他线程；异步执行时在新线程里重新 {@link #callAs}。
 */
public final class MerchantContext {

    private static final ThreadLocal<Long> CURRENT = new ThreadLocal<>();

    private MerchantContext() {
    }

    /** 当前商户 ID；没有商户上下文时返回 null。 */
    public static Long get() {
        return CURRENT.get();
    }

    /**
     * 当前商户 ID。
     *
     * @throws MissingMerchantContextException 没有商户上下文
     */
    public static long require() {
        Long merchantId = CURRENT.get();
        if (merchantId == null) {
            throw new MissingMerchantContextException();
        }
        return merchantId;
    }

    /** 在指定商户上下文里执行，结束后恢复原来的上下文。 */
    public static <T> T callAs(long merchantId, Supplier<T> action) {
        Long previous = CURRENT.get();
        CURRENT.set(merchantId);
        try {
            return action.get();
        } finally {
            restore(previous);
        }
    }

    /** 在指定商户上下文里执行，结束后恢复原来的上下文。 */
    public static void runAs(long merchantId, Runnable action) {
        callAs(merchantId, () -> {
            action.run();
            return null;
        });
    }

    /** 由请求过滤器使用：设置后必须在 finally 里 {@link #clear()}。业务代码请用 {@link #callAs}。 */
    public static void set(long merchantId) {
        CURRENT.set(merchantId);
    }

    public static void clear() {
        CURRENT.remove();
    }

    private static void restore(Long previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }
}
