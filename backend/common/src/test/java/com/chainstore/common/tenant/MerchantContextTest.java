package com.chainstore.common.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class MerchantContextTest {

    @AfterEach
    void clear() {
        MerchantContext.clear();
    }

    @Test
    void emptyByDefaultAndRequireFails() {
        assertThat(MerchantContext.get()).isNull();
        assertThatThrownBy(MerchantContext::require).isInstanceOf(MissingMerchantContextException.class);
    }

    @Test
    void callAsSetsAndRestoresPreviousContext() {
        MerchantContext.set(1L);

        Long inner = MerchantContext.callAs(2L, MerchantContext::require);

        assertThat(inner).isEqualTo(2L);
        assertThat(MerchantContext.require()).isEqualTo(1L);
    }

    @Test
    void contextIsClearedEvenWhenActionThrows() {
        assertThatThrownBy(() -> MerchantContext.runAs(9L, () -> {
            throw new IllegalArgumentException("boom");
        })).isInstanceOf(IllegalArgumentException.class);

        assertThat(MerchantContext.get()).isNull();
    }

    @Test
    void contextDoesNotLeakToOtherThreads() {
        MerchantContext.set(1L);

        Long seenElsewhere = CompletableFuture.supplyAsync(MerchantContext::get).join();

        assertThat(seenElsewhere).isNull();
    }
}
