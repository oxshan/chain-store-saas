package com.chainstore.order.convert;

import com.chainstore.common.storage.ObjectStorage;
import com.chainstore.common.tenant.MerchantContext;
import java.time.Duration;
import org.springframework.beans.factory.ObjectProvider;

public final class OrderImageConvert {

    private OrderImageConvert() {
    }

    public static String imageUrl(String key, ObjectProvider<ObjectStorage> storage) {
        if (key == null || key.isBlank()) {
            return null;
        }
        if (key.startsWith("https://") || key.startsWith("http://")) {
            return key;
        }
        long merchantId = MerchantContext.require();
        if (!key.startsWith("product/" + merchantId + "/") && !key.startsWith("merchants/" + merchantId + "/")
                && !key.startsWith("public/merchants/" + merchantId + "/")) {
            return null;
        }
        ObjectStorage client = storage.getIfAvailable();
        return client == null ? null : client.presignDownload(ObjectStorage.Bucket.PUBLIC, key, Duration.ofHours(12));
    }
}
