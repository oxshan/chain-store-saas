package com.chainstore.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/** 恢复跟随总部。 */
@Data
public class BranchProductFollowReqDTO {

    @Schema(description = "要恢复的字段（price、status、title 等）；不传或为空 = 全部恢复，并同步到总部最新内容")
    @Size(max = 10, message = "字段过多")
    private List<@NotBlank(message = "字段不能为空") String> fields;
}
