package com.chainstore.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.chainstore.common.error.BizException;
import java.util.List;
import org.junit.jupiter.api.Test;

class CursorPagingTest {

    record IdCursor(String id) {
    }

    @Test
    void cursorRoundTrips() {
        String encoded = CursorCodec.encode(new IdCursor("1234567890123456789"));

        assertThat(encoded).matches("[A-Za-z0-9_-]+");
        assertThat(CursorCodec.decode(encoded, IdCursor.class)).isEqualTo(new IdCursor("1234567890123456789"));
    }

    @Test
    void blankCursorMeansFirstPage() {
        assertThat(CursorCodec.decode(null, IdCursor.class)).isNull();
        assertThat(CursorCodec.decode(" ", IdCursor.class)).isNull();
    }

    @Test
    void garbageCursorIsRejectedWithBizError() {
        assertThatThrownBy(() -> CursorCodec.decode("not base64 !!", IdCursor.class))
                .isInstanceOf(BizException.class).extracting(e -> ((BizException) e).code()).isEqualTo(100006);
        assertThatThrownBy(() -> CursorCodec.decode("bm90IGpzb24", IdCursor.class)) // "not json"
                .isInstanceOf(BizException.class).extracting(e -> ((BizException) e).code()).isEqualTo(100006);
        assertThatThrownBy(() -> CursorCodec.decode("bnVsbA", IdCursor.class)) // "null"
                .isInstanceOf(BizException.class).extracting(e -> ((BizException) e).code()).isEqualTo(100006);
    }

    @Test
    void extraRowSignalsMorePagesAndIsNotReturned() {
        CursorPageResult<String> result = CursorPageResult.of(List.of(1, 2, 3), 2, i -> "c" + i, i -> "v" + i);

        assertThat(result.list()).containsExactly("v1", "v2");
        assertThat(result.hasMore()).isTrue();
        assertThat(result.nextCursor()).isEqualTo("c2");
    }

    @Test
    void lastPageHasNoCursor() {
        CursorPageResult<String> exact = CursorPageResult.of(List.of(1, 2), 2, i -> "c" + i, i -> "v" + i);
        CursorPageResult<String> empty = CursorPageResult.of(List.<Integer>of(), 2, i -> "c" + i, i -> "v" + i);

        assertThat(exact.hasMore()).isFalse();
        assertThat(exact.nextCursor()).isNull();
        assertThat(exact.list()).hasSize(2);
        assertThat(empty.list()).isEmpty();
        assertThat(empty.hasMore()).isFalse();
    }

    @Test
    void cursorQueryClampsPageSize() {
        CursorQuery query = new CursorQuery();
        query.setPageSize(500);
        query.setCursor("");

        assertThat(query.getPageSize()).isEqualTo(100);
        assertThat(query.getCursor()).isNull();
    }
}
