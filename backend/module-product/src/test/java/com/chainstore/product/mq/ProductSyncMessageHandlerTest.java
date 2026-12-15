package com.chainstore.product.mq;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.common.error.BizException;
import com.chainstore.product.api.ProductErrorCode;
import org.junit.jupiter.api.Test;

class ProductSyncMessageHandlerTest {

    @Test
    void failureReasonHidesInternalExceptionDetails() {
        assertThat(ProductSyncMessageHandler.reasonOf(new BizException(ProductErrorCode.PRODUCT_NOT_FOUND)))
                .isEqualTo("商品不存在");
        assertThat(ProductSyncMessageHandler.reasonOf(new IllegalStateException("SQL deadlock on table foo")))
                .doesNotContain("SQL")
                .isEqualTo("系统繁忙，同步失败，请稍后重试");
    }
}
