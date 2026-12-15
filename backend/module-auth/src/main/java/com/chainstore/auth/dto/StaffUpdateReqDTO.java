package com.chainstore.auth.dto;

import com.chainstore.auth.api.StaffRole;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Data;

/** 修改员工的角色与门店。 */
@Data
public class StaffUpdateReqDTO {

    @NotNull(message = "请选择角色")
    private StaffRole role;

    @Size(max = 200, message = "门店过多")
    private List<@NotNull(message = "门店不能为空") Long> storeIds;
}