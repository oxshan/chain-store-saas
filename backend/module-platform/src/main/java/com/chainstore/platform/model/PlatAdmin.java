package com.chainstore.platform.model;

import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.chainstore.common.data.BaseEntity;
import com.chainstore.platform.enums.EnableStatus;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 平台管理员。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("plat_admin")
public class PlatAdmin extends BaseEntity {

    private String username;
    private String passwordHash;
    private String name;
    private EnableStatus status;
    @TableLogic
    private Boolean deleted;
}
