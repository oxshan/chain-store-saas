package com.chainstore.fulfillment.internal.logistics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class Kuaidi100PropertiesTest {

    private static final String URL = "http://localhost:8093";
    private static final String CALLBACK = "http://localhost:8080/api/callback/v1/logistics/kuaidi100";
    private static final String SALT = "0123456789abcdef";

    @Test
    void trimsValuesStripsTrailingSlashAndDefaultsTimeout() {
        Kuaidi100Properties properties = new Kuaidi100Properties(" http://localhost:8093/ ", " customer ", " key ", CALLBACK, SALT, null);

        assertThat(properties.baseUrl()).isEqualTo("http://localhost:8093");
        assertThat(properties.customer()).isEqualTo("customer");
        assertThat(properties.key()).isEqualTo("key");
        assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(5));
        assertThat(new Kuaidi100Properties(URL, "c", "k", CALLBACK, SALT, Duration.ofSeconds(2)).timeout()).isEqualTo(Duration.ofSeconds(2));
    }

    @Test
    void credentialsHaveNoDefaults() {
        assertThatThrownBy(() -> new Kuaidi100Properties(URL, "", "k", CALLBACK, SALT, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("KUAIDI100_CUSTOMER");
        assertThatThrownBy(() -> new Kuaidi100Properties(URL, "c", null, CALLBACK, SALT, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("KUAIDI100_KEY");
        assertThatThrownBy(() -> new Kuaidi100Properties(URL, "c", "k", CALLBACK, null, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("LOGISTICS_CALLBACK_SALT");
        // salt 至少 16 字节
        assertThatThrownBy(() -> new Kuaidi100Properties(URL, "c", "k", CALLBACK, "0123456789abcde", null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("16");
    }

    @Test
    void urlsMustBeHttp() {
        assertThatThrownBy(() -> new Kuaidi100Properties(null, "c", "k", CALLBACK, SALT, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("KUAIDI100_URL");
        assertThatThrownBy(() -> new Kuaidi100Properties("ftp://example.com", "c", "k", CALLBACK, SALT, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("http");
        assertThatThrownBy(() -> new Kuaidi100Properties(URL, "c", "k", "not a url", SALT, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("LOGISTICS_CALLBACK_URL");
    }
}
