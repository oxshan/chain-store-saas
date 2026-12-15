package com.chainstore.common.data;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import java.time.LocalDateTime;

/**
 * 实体基类：主键与公共列（data-model 第 0 节）。
 *
 * <ul>
 *   <li>{@code id}：雪花 ID，插入时自动生成；</li>
 *   <li>{@code createdAt / updatedAt / createdBy / updatedBy}：插入、更新时自动填充（操作人取当前登录用户，系统任务为 null）。</li>
 * </ul>
 * 时间用 {@link LocalDateTime}，含义是 Asia/Shanghai 的本地时间（数据库列为 DATETIME(3)）。
 * 商户业务表<b>不要</b>在实体里声明 merchantId 的 setter 逻辑去手工赋值：插入时由多租户插件写入。
 * 配置类表需要逻辑删除时，在实体里自己声明 {@code @TableLogic private Boolean deleted;}。
 */
public abstract class BaseEntity {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    @TableField(fill = FieldFill.INSERT)
    private Long createdBy;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updatedBy;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
    }

    public Long getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(Long updatedBy) {
        this.updatedBy = updatedBy;
    }
}
