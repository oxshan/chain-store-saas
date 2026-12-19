package com.chainstore.app.demo.dto;

import com.chainstore.app.demo.enums.DemoNoteStatus;
import java.time.LocalDateTime;

/**
 * 示例记录响应对象。
 *
 * @param id          雪花 ID，JSON 里是字符串
 * @param priceAmount 单位分，JSON 里是数字
 * @param createdAt   JSON 里是 ISO 8601 带时区
 */
public record DemoNoteRspDTO(Long id, String title, DemoNoteStatus status, Long priceAmount, LocalDateTime createdAt) {
}
