package com.chainstore.auth.dto;

import com.chainstore.auth.api.StaffRole;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/** 添加员工。 */
@Data
public class StaffCreateReqDTO {

    @NotBlank(message = "请输入手机号")
    @Pattern(regexp = StaffDtoPatterns.PHONE, message = "手机号格式不正确")
    private String phone;

    @Schema(description = "姓名；手机号已有账号（在别的商户任职）时沿用原姓名，可不填")
    @Size(max = 32, message = "姓名最多 32 个字")
    private String name;

    @NotNull(message = "请选择角色")
    private StaffRole role;

    @Schema(description = "店长、店员必填；老板、管理员忽略（可访问全部门店）")
    @Size(max = 200, message = "门店过多")
    private List<@NotNull(message = "门店不能为空") Long> storeIds;
}