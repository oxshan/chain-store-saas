package com.chainstore.product.dto;

import com.chainstore.product.enums.RevokedFieldAction;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/** 保存商品同步策略。 */
@Data
public class SyncPolicySaveReqDTO {

    @Schema(description = "门店可改字段：price、status、title、main_image_key、detail_html、presale_lead_minutes")
    @NotNull(message = "请选择门店可改字段")
    @Size(max = 10, message = "字段过多")
    private List<@NotBlank(message = "字段不能为空") String> branchEditableFields;

    @NotNull(message = "请选择是否自动下发新商品")
    private Boolean autoDistributeNew;

    @Schema(description = "取消门店某字段的修改权限时，门店已改过的值怎么处理；默认 KEEP（保留门店现值，仅禁止继续修改）")
    private RevokedFieldAction revokedFieldAction;
}
