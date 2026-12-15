package com.chainstore.common.idempotent;

import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 基于 Redis 的幂等存储。
 *
 * <p>值的格式：处理中为 {@code P}；完成后为 {@code D<状态码>:<响应体 JSON>}。
 * 处理中标记的有效期较短（默认 5 分钟），避免实例在处理中途宕机后 key 被占用 24 小时。
 */
public class RedisIdempotencyStore implements IdempotencyStore {

    private static final String PROCESSING = "P";
    private static final char DONE = 'D';

    private final StringRedisTemplate redis;
    private final Duration processingTtl;
    private final Duration resultTtl;

    public RedisIdempotencyStore(StringRedisTemplate redis, Duration processingTtl, Duration resultTtl) {
        this.redis = redis;
        this.processingTtl = processingTtl;
        this.resultTtl = resultTtl;
    }

    @Override
    public Begin begin(String key) {
        Boolean acquired = redis.opsForValue().setIfAbsent(key, PROCESSING, processingTtl);
        if (Boolean.TRUE.equals(acquired)) {
            return new Begin(State.ACQUIRED, null);
        }
        String value = redis.opsForValue().get(key);
        if (value == null) {
            // 刚好过期或被释放：再抢一次，抢不到就当作处理中
            acquired = redis.opsForValue().setIfAbsent(key, PROCESSING, processingTtl);
            return new Begin(Boolean.TRUE.equals(acquired) ? State.ACQUIRED : State.IN_PROGRESS, null);
        }
        if (value.charAt(0) == DONE) {
            int colon = value.indexOf(':');
            int status = Integer.parseInt(value.substring(1, colon));
            return new Begin(State.COMPLETED, new StoredResponse(status, value.substring(colon + 1)));
        }
        return new Begin(State.IN_PROGRESS, null);
    }

    @Override
    public void complete(String key, StoredResponse response) {
        redis.opsForValue().set(key, DONE + Integer.toString(response.status()) + ":" + response.body(), resultTtl);
    }

    @Override
    public void release(String key) {
        redis.delete(key);
    }
}
