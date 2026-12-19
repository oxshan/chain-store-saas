package com.chainstore.app.demo.dto;

import com.chainstore.app.demo.enums.DemoNoteStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 示例记录创建请求。 */
public record DemoNoteCreateReqDTO(
        @Schema(description = "标题，商户内唯一") @NotBlank(message = "不能为空") @Size(max = 64, message = "最长 64 个字符") String title,
        @Schema(description = "价格，单位分") @NotNull(message = "不能为空") @Min(value = 1, message = "必须大于 0") Long priceAmount,
        @Schema(description = "状态，默认 DRAFT") DemoNoteStatus status) {
}
