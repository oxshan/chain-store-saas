package com.chainstore.common.web;

import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import tools.jackson.databind.json.JsonMapper;

/**
 * 游标编解码：游标内容是一个小的 JSON 对象（例如 {@code {"id":"123"}}），对外用 URL 安全的 Base64 表示。
 * 游标对前端不透明；内容来自客户端，解码后仍要当作不可信输入使用（只用于排序条件，不用于权限判断）。
 */
public final class CursorCodec {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private CursorCodec() {
    }

    public static String encode(Object cursor) {
        byte[] json = MAPPER.writeValueAsBytes(cursor);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json);
    }

    /**
     * @return 解码结果；{@code cursor} 为空时返回 null（表示第一页）
     * @throws BizException 游标不是合法的编码
     */
    public static <T> T decode(String cursor, Class<T> type) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            byte[] json = Base64.getUrlDecoder().decode(cursor.getBytes(StandardCharsets.US_ASCII));
            T value = MAPPER.readValue(json, type);
            if (value == null) {
                throw new BizException(CommonErrorCode.CURSOR_INVALID);
            }
            return value;
        } catch (IllegalArgumentException | tools.jackson.core.JacksonException e) {
            throw BizException.withCause(CommonErrorCode.CURSOR_INVALID, e);
        }
    }
}
