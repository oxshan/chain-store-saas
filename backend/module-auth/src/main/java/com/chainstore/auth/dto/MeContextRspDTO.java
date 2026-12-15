package com.chainstore.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 当前员工的上下文：商户、身份、可访问门店、权限点。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MeContextRspDTO {

    private MeMerchantRspDTO merchant;
    private MeStaffRspDTO staff;
    private boolean passwordSet;
    @Schema(description = "是否可访问全部门店（老板、管理员）")
    private boolean allLocations;
    @Schema(description = "可访问的门店 / 仓库")
    private List<StoreRspDTO> stores;
    @Schema(description = "权限点；前端据此渲染菜单和按钮（有 view 没有 edit = 只读）")
    private Set<String> permissions;
}