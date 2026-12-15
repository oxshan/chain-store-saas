package com.chainstore.common.testapp;

import com.chainstore.common.idempotent.IdempotencyStore;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** 测试用的内存幂等存储；Redis 实现在 app 模块的集成测试里验证。 */
@Component
public class InMemoryIdempotencyStore implements IdempotencyStore {

    private static final StoredResponse PROCESSING = new StoredResponse(0, "");
    private final Map<String, StoredResponse> data = new ConcurrentHashMap<>();

    @Override
    public Begin begin(String key) {
        StoredResponse existing = data.putIfAbsent(key, PROCESSING);
        if (existing == null) {
            return new Begin(State.ACQUIRED, null);
        }
        return existing == PROCESSING ? new Begin(State.IN_PROGRESS, null) : new Begin(State.COMPLETED, existing);
    }

    @Override
    public void complete(String key, StoredResponse response) {
        data.put(key, response);
    }

    @Override
    public void release(String key) {
        data.remove(key);
    }

    public int size() {
        return data.size();
    }

    public void clear() {
        data.clear();
    }
}
