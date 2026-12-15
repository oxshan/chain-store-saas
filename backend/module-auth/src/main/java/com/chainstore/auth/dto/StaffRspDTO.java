package com.chainstore.auth.dto;

import com.chainstore.auth.api.StaffRole;
import com.chainstore.auth.enums.StaffStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 员工列表 / 详情。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StaffRspDTO {

    private Long id;
    private String name;
    @Schema(description = "手机号（本商户员工可见完整号码，便于联系）")
    private String phone;
    private StaffRole role;
    private boolean allLocations;
    private List<StoreRspDTO> stores;
    private StaffStatus status;
    private boolean passwordSet;
    @Schema(description = "当前登录员工能否编辑 / 停用该员工")
    private boolean editable;
    private LocalDateTime createdAt;
}