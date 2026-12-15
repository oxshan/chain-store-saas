package com.chainstore.auth.dto;

import com.chainstore.auth.api.StaffRole;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class MeStaffRspDTO {

    private Long id;
    private String name;
    @Schema(description = "脱敏手机号")
    private String phone;
    private StaffRole role;
}