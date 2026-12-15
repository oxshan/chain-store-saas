package com.chainstore.auth.dto;

import com.chainstore.auth.enums.StaffStatus;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 启用 / 停用员工。 */
@Data
public class StaffStatusReqDTO {

    @NotNull(message = "请选择状态")
    private StaffStatus status;
}