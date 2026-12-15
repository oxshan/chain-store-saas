package com.chainstore.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BizExceptionTest {

    @Test
    void messageUsesErrorCodeTextWhenNoArgs() {
        BizException e = new BizException(CommonErrorCode.PARAM_INVALID);

        assertThat(e.code()).isEqualTo(100001);
        assertThat(e.getMessage()).isEqualTo("参数校验失败");
        assertThat(e.data()).isNull();
    }

    @Test
    void messagePlaceholdersAreFilledFromArgs() {
        BizException e = new BizException(CommonErrorCode.SORT_NOT_ALLOWED, "price,up");

        assertThat(e.getMessage()).isEqualTo("不支持的排序方式：price,up");
    }

    @Test
    void keepsDataAndCause() {
        RuntimeException cause = new RuntimeException("boom");

        assertThat(BizException.withData(CommonErrorCode.PARAM_INVALID, "d").data()).isEqualTo("d");
        assertThat(BizException.withCause(CommonErrorCode.CURSOR_INVALID, cause).getCause()).isSameAs(cause);
    }

    @Test
    void commonCodesAreSixDigitsInModule10AndUnique() {
        Set<Integer> seen = new HashSet<>();
        for (CommonErrorCode code : CommonErrorCode.values()) {
            assertThat(code.code()).as(code.name()).isBetween(100000, 109999);
            assertThat(seen.add(code.code())).as("重复的错误码 %s", code.code()).isTrue();
        }
    }

    @Test
    void onlyProtocolLevelErrorsUseNon200Status() {
        assertThat(CommonErrorCode.PARAM_INVALID.httpStatus()).isEqualTo(200);
        assertThat(CommonErrorCode.REQUEST_IN_PROGRESS.httpStatus()).isEqualTo(200);
        assertThat(CommonErrorCode.UNAUTHORIZED.httpStatus()).isEqualTo(401);
        assertThat(CommonErrorCode.FORBIDDEN.httpStatus()).isEqualTo(403);
        assertThat(CommonErrorCode.NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(CommonErrorCode.INTERNAL_ERROR.httpStatus()).isEqualTo(500);
    }
}
