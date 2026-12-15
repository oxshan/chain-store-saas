package com.chainstore.auth.internal.staff;

import com.chainstore.auth.api.StaffRole;
import com.chainstore.common.web.PageQuery;
import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** 商户后台登录、当前上下文、员工管理接口的请求与响应。 */
public final class StaffDtos {

    static final String PHONE_REGEX = "^1[3-9]\\d{9}$";
    /** 8–32 位，至少包含字母和数字，只允许可见 ASCII 字符 */
    static final String PASSWORD_REGEX = "^(?=.*[A-Za-z])(?=.*\\d)[\\x21-\\x7E]{8,32}$";
    static final String PASSWORD_MESSAGE = "密码为 8–32 位，需同时包含字母和数字";

    private StaffDtos() {
    }

    // ---------- 登录 ----------

    public record PasswordLoginRequest(
            @Schema(example = "13900139000")
            @NotBlank(message = "请输入手机号") @Pattern(regexp = PHONE_REGEX, message = "手机号格式不正确") String phone,
            @NotBlank(message = "请输入密码") @Size(max = 64, message = "密码过长") String password) {
    }

    public record SendCodeRequest(
            @NotBlank(message = "请输入手机号") @Pattern(regexp = PHONE_REGEX, message = "手机号格式不正确") String phone) {
    }

    public record SendCodeResponse(@Schema(description = "多少秒后可以再次获取") int retryAfterSeconds) {
    }

    public record SmsLoginRequest(
            @NotBlank(message = "请输入手机号") @Pattern(regexp = PHONE_REGEX, message = "手机号格式不正确") String phone,
            @Schema(description = "6 位验证码")
            @NotBlank(message = "请输入验证码") @Pattern(regexp = "^\\d{6}$", message = "验证码是 6 位数字") String code) {
    }

    @Schema(description = "登录第一步的结果。只属于一个可进入的商户时直接带上 session；否则用 ticket 调 select-merchant")
    public record LoginResult(
            @Schema(description = "选择商户用的凭证，10 分钟有效；不能访问其他接口") String ticket,
            @Schema(description = "账号是否已设置密码；false 时前端引导设置密码") boolean passwordSet,
            @Schema(description = "该账号所属的商户") List<MerchantOption> merchants,
            @Schema(description = "只有一个可进入的商户时直接登录，否则为 null") MerchantSession session) {
    }

    public record MerchantOption(
            Long merchantId,
            String shopCode,
            String name,
            StaffRole role,
            @Schema(description = "是否可进入") boolean selectable,
            @Schema(description = "不可进入的原因；可进入时为 null") String reason,
            @Schema(description = "套餐是否已到期（到期仍可登录，提示续期）") boolean planExpired) {
    }

    public record SelectMerchantRequest(
            @NotBlank(message = "登录已过期，请重新登录") String ticket,
            @NotNull(message = "请选择商户") Long merchantId) {
    }

    public record SwitchMerchantRequest(@NotNull(message = "请选择商户") Long merchantId) {
    }

    public record MerchantSession(
            @Schema(description = "商户 token：Authorization: Bearer <token>") String token,
            LocalDateTime expiresAt,
            Long merchantId,
            StaffRole role,
            boolean passwordSet) {
    }

    public record ChangePasswordRequest(
            @Schema(description = "原密码；账号还没有设置过密码时不传")
            @Size(max = 64, message = "密码过长") String oldPassword,
            @NotBlank(message = "请输入新密码") @Pattern(regexp = PASSWORD_REGEX, message = PASSWORD_MESSAGE) String newPassword) {
    }

    // ---------- 当前上下文 ----------

    public record MeContext(
            MerchantView merchant,
            StaffView staff,
            boolean passwordSet,
            @Schema(description = "是否可访问全部门店（老板、管理员）") boolean allLocations,
            @Schema(description = "可访问的门店 / 仓库") List<StoreView> stores,
            @Schema(description = "权限点；前端据此渲染菜单和按钮（有 view 没有 edit = 只读）") Set<String> permissions) {
    }

    public record MerchantView(
            Long id,
            String shopCode,
            String name,
            BusinessMode businessMode,
            InventoryMode inventoryMode,
            MerchantStatus status,
            LocalDateTime planExpireAt,
            @Schema(description = "套餐已到期：后台可用，C 端暂停营业，提示续期") boolean planExpired) {
    }

    public record StaffView(Long id, String name, @Schema(description = "脱敏手机号") String phone, StaffRole role) {
    }

    public record StoreView(Long id, String name, String code, @Schema(description = "STORE / WAREHOUSE") String type,
            @Schema(description = "ACTIVE / DISABLED") String status) {
    }

    // ---------- 员工管理 ----------

    public static class StaffQuery extends PageQuery {

        @Schema(description = "手机号或姓名")
        private String keyword;
        private StaffRole role;
        @Schema(description = "ACTIVE / DISABLED")
        private String status;
        @Schema(description = "只看分配了该门店的员工（老板、管理员不在结果里）")
        private Long storeId;

        public String getKeyword() {
            return keyword;
        }

        public void setKeyword(String keyword) {
            this.keyword = keyword;
        }

        public StaffRole getRole() {
            return role;
        }

        public void setRole(StaffRole role) {
            this.role = role;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public Long getStoreId() {
            return storeId;
        }

        public void setStoreId(Long storeId) {
            this.storeId = storeId;
        }
    }

    public record StaffItem(
            Long id,
            String name,
            @Schema(description = "手机号（本商户员工可见完整号码，便于联系）") String phone,
            StaffRole role,
            boolean allLocations,
            List<StoreView> stores,
            @Schema(description = "ACTIVE / DISABLED") String status,
            boolean passwordSet,
            @Schema(description = "当前登录员工能否编辑 / 停用该员工") boolean editable,
            LocalDateTime createdAt) {
    }

    public record CreateStaffRequest(
            @NotBlank(message = "请输入手机号") @Pattern(regexp = PHONE_REGEX, message = "手机号格式不正确") String phone,
            @Schema(description = "姓名；手机号已有账号（在别的商户任职）时沿用原姓名，可不填")
            @Size(max = 32, message = "姓名最多 32 个字") String name,
            @NotNull(message = "请选择角色") StaffRole role,
            @Schema(description = "店长、店员必填；老板、管理员忽略（可访问全部门店）")
            @Size(max = 200, message = "门店过多") List<@NotNull(message = "门店不能为空") Long> storeIds) {
    }

    public record UpdateStaffRequest(
            @NotNull(message = "请选择角色") StaffRole role,
            @Size(max = 200, message = "门店过多") List<@NotNull(message = "门店不能为空") Long> storeIds) {
    }

    public record UpdateStatusRequest(
            @NotBlank(message = "请选择状态") @Pattern(regexp = "^(ACTIVE|DISABLED)$", message = "状态只能是 ACTIVE 或 DISABLED")
            String status) {
    }
}
