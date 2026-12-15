package com.chainstore.app.demo;

import com.chainstore.common.web.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

/** 示例接口的请求 / 响应对象。 */
public final class DemoNoteDtos {

    private DemoNoteDtos() {
    }

    public record CreateRequest(
            @Schema(description = "标题，商户内唯一") @NotBlank(message = "不能为空") @Size(max = 64, message = "最长 64 个字符") String title,
            @Schema(description = "价格，单位分") @NotNull(message = "不能为空") @Min(value = 1, message = "必须大于 0") Long priceAmount,
            @Schema(description = "状态，默认 DRAFT") DemoNoteStatus status) {
    }

    /**
     * @param id          雪花 ID，JSON 里是字符串
     * @param priceAmount 单位分，JSON 里是数字
     * @param createdAt   JSON 里是 ISO 8601 带时区
     */
    public record NoteView(Long id, String title, DemoNoteStatus status, Long priceAmount, LocalDateTime createdAt) {

        static NoteView of(DemoNote note) {
            return new NoteView(note.getId(), note.getTitle(), note.getStatus(), note.getPriceAmount(), note.getCreatedAt());
        }
    }

    /** 列表筛选条件：继承 PageQuery 得到 pageNo / pageSize / sort。 */
    public static class ListQuery extends PageQuery {

        @Schema(description = "按状态筛选")
        private DemoNoteStatus status;

        public DemoNoteStatus getStatus() {
            return status;
        }

        public void setStatus(DemoNoteStatus status) {
            this.status = status;
        }
    }
}
