package com.chainstore.platform.internal;

import com.chainstore.common.web.PageQuery;
import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantStatus;
import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

/** 平台 / 商户模块接口的请求与响应对象。 */
public final class PlatformDtos {

    private PlatformDtos() {
    }

    // ---------- 平台登录 ----------

    public record LoginRequest(
            @Schema(description = "管理员账号") @NotBlank(message = "不能为空") @Size(max = 64, message = "最长 64 个字符") String username,
            @Schema(description = "登录密码") @NotBlank(message = "不能为空") @Size(max = 128, message = "最长 128 个字符") String password) {
    }

    /**
     * @param token     平台 token，放在请求头 {@code Authorization: Bearer <token>}
     * @param expiresAt token 过期时间
     */
    public record LoginResult(String token, LocalDateTime expiresAt, AdminView admin) {
    }

    public record AdminView(Long id, String username, String name) {
    }

    // ---------- 套餐 ----------

    public record PlanRequest(
            @Schema(description = "套餐名称") @NotBlank(message = "不能为空") @Size(max = 64, message = "最长 64 个字符") String name,
            @Schema(description = "门店 + 仓库总数上限") @NotNull(message = "不能为空") @Min(value = 1, message = "至少为 1")
            @Max(value = 10000, message = "不能超过 10000") Integer maxStores,
            @Schema(description = "商品数上限") @NotNull(message = "不能为空") @Min(value = 1, message = "至少为 1")
            @Max(value = 1000000, message = "不能超过 1000000") Integer maxProducts,
            @Schema(description = "状态；新建时默认 ACTIVE，更新时不传则不变") EnableStatus status) {
    }

    public record PlanStatusRequest(@Schema(description = "ACTIVE / DISABLED") @NotNull(message = "不能为空") EnableStatus status) {
    }

    /** @param merchantCount 正在使用该套餐的商户数 */
    public record PlanView(Long id, String name, Integer maxStores, Integer maxProducts, EnableStatus status,
            Integer merchantCount, LocalDateTime createdAt) {

        static PlanView of(Plan plan, int merchantCount) {
            return new PlanView(plan.getId(), plan.getName(), plan.getMaxStores(), plan.getMaxProducts(), plan.getStatus(),
                    merchantCount, plan.getCreatedAt());
        }
    }

    public static class PlanQuery extends PageQuery {

        @Schema(description = "按状态筛选")
        private EnableStatus status;

        public EnableStatus getStatus() {
            return status;
        }

        public void setStatus(EnableStatus status) {
            this.status = status;
        }
    }

    // ---------- 入驻申请 ----------

    public record ApplicationSubmitRequest(
            @Schema(description = "企业 / 个体主体名称") @NotBlank(message = "不能为空") @Size(max = 128, message = "最长 128 个字符") String companyName,
            @Schema(description = "统一社会信用代码，18 位") @NotBlank(message = "不能为空")
            @Pattern(regexp = "[0-9A-Z]{18}", message = "应为 18 位数字或大写字母") String licenseNo,
            @Schema(description = "营业执照对象 key（先调 license-upload-url 取上传地址，上传成功后提交返回的 key）")
            @Size(max = 255, message = "最长 255 个字符") String licenseFileKey,
            @Schema(description = "联系人") @NotBlank(message = "不能为空") @Size(max = 64, message = "最长 64 个字符") String contactName,
            @Schema(description = "联系人手机号") @NotBlank(message = "不能为空")
            @Pattern(regexp = "1[3-9]\\d{9}", message = "手机号格式不正确") String contactPhone,
            @Schema(description = "拟开店铺名称") @NotBlank(message = "不能为空") @Size(max = 64, message = "最长 64 个字符") String shopName,
            @Schema(description = "经营模式：SINGLE 单店 / CHAIN 连锁") @NotNull(message = "不能为空") BusinessMode businessMode) {
    }

    /** @param resubmitted true = 在上次被驳回的申请上重新提交 */
    public record ApplicationSubmitResult(Long id, ApplicationStatus status, boolean resubmitted) {
    }

    public record LicenseUploadRequest(
            @Schema(description = "文件类型：image/jpeg、image/png、application/pdf") @NotBlank(message = "不能为空")
            @Size(max = 64, message = "最长 64 个字符") String contentType,
            @Schema(description = "文件大小（字节），最大 10MB；上传的文件必须正好是这个大小") @NotNull(message = "不能为空")
            @Min(value = 1, message = "文件不能为空") @Max(value = 10 * 1024 * 1024, message = "文件不能超过 10MB")
            @JsonFormat(shape = JsonFormat.Shape.NUMBER) Long size) {
    }

    public record ApplicantSmsCodeRequest(
            @Schema(description = "申请时填写的联系人手机号") @NotBlank(message = "不能为空")
            @Pattern(regexp = "1[3-9]\\d{9}", message = "手机号格式不正确") String contactPhone) {
    }

    /** @param retryAfterSeconds 多少秒后可以再次获取 */
    public record ApplicantSmsCodeResult(int retryAfterSeconds) {
    }

    public record StatusQueryRequest(
            @Schema(description = "申请时填写的联系人手机号") @NotBlank(message = "不能为空")
            @Pattern(regexp = "1[3-9]\\d{9}", message = "手机号格式不正确") String contactPhone,
            @Schema(description = "短信验证码（先调 sms-code 获取）") @NotBlank(message = "请输入验证码")
            @Pattern(regexp = "\\d{6}", message = "验证码是 6 位数字") String code) {
    }

    /**
     * 申请人查询到的审核进度。只有通过了短信验证码的手机号才能拿到。
     *
     * @param shopCode     审核通过后的店铺编码，店铺入口为 {@code /s/{shopCode}}
     * @param planName     审核通过时分配的套餐
     * @param rejectedForm 被驳回时带出上次填写的内容，供修改后重新提交；其他状态为 null
     */
    public record ApplicationProgress(ApplicationStatus status, String shopName, BusinessMode businessMode, String rejectReason,
            LocalDateTime submittedAt, LocalDateTime reviewedAt, String shopCode, String planName,
            LocalDateTime planExpireAt, RejectedForm rejectedForm) {
    }

    /**
     * 被驳回的申请上次填写的内容。营业执照不带出：对象 key 不外传，重新提交时需要重新上传。
     */
    public record RejectedForm(String companyName, String licenseNo, String contactName, String contactPhone, String shopName,
            BusinessMode businessMode) {
    }

    public static class ApplicationQuery extends PageQuery {

        @Schema(description = "按状态筛选")
        private ApplicationStatus status;
        @Schema(description = "按经营模式筛选")
        private BusinessMode businessMode;
        @Schema(description = "搜索主体名称 / 店铺名 / 手机号")
        private String keyword;

        public ApplicationStatus getStatus() {
            return status;
        }

        public void setStatus(ApplicationStatus status) {
            this.status = status;
        }

        public BusinessMode getBusinessMode() {
            return businessMode;
        }

        public void setBusinessMode(BusinessMode businessMode) {
            this.businessMode = businessMode;
        }

        public String getKeyword() {
            return keyword;
        }

        public void setKeyword(String keyword) {
            this.keyword = keyword;
        }
    }

    /** @param submittedAt 首次提交时间 */
    public record ApplicationListItem(Long id, String companyName, String licenseNo, String shopName, BusinessMode businessMode,
            String contactName, String contactPhone, ApplicationStatus status, LocalDateTime submittedAt, LocalDateTime reviewedAt) {

        static ApplicationListItem of(MerchantApplication a) {
            return new ApplicationListItem(a.getId(), a.getCompanyName(), a.getLicenseNo(), a.getShopName(), a.getBusinessMode(),
                    a.getContactName(), a.getContactPhone(), a.getStatus(), a.getCreatedAt(), a.getReviewedAt());
        }
    }

    /**
     * @param licenseFileUrl 营业执照的临时查看地址（15 分钟有效）；没有上传或文件服务未配置时为 null
     * @param reviewedByName 审核人姓名
     * @param shopCode       审核通过后生成的店铺编码
     */
    public record ApplicationDetail(Long id, String companyName, String licenseNo, String licenseFileUrl, String shopName,
            BusinessMode businessMode, String contactName, String contactPhone, ApplicationStatus status, String rejectReason,
            LocalDateTime submittedAt, Long reviewedBy, String reviewedByName, LocalDateTime reviewedAt, Long merchantId,
            String shopCode) {
    }

    public record ApproveRequest(
            @Schema(description = "分配的套餐") @NotNull(message = "不能为空") Long planId,
            @Schema(description = "套餐有效期至") @NotNull(message = "不能为空") LocalDateTime planExpireAt) {
    }

    public record ApproveResult(Long merchantId, String shopCode) {
    }

    public record RejectRequest(
            @Schema(description = "驳回原因，申请人可见") @NotBlank(message = "请填写驳回原因") @Size(max = 255, message = "最长 255 个字符") String reason) {
    }

    // ---------- 商户 ----------

    public static class MerchantQuery extends PageQuery {

        @Schema(description = "按状态筛选")
        private MerchantStatus status;
        @Schema(description = "按套餐筛选")
        private Long planId;
        @Schema(description = "搜索商户名称 / shopCode")
        private String keyword;

        public MerchantStatus getStatus() {
            return status;
        }

        public void setStatus(MerchantStatus status) {
            this.status = status;
        }

        public Long getPlanId() {
            return planId;
        }

        public void setPlanId(Long planId) {
            this.planId = planId;
        }

        public String getKeyword() {
            return keyword;
        }

        public void setKeyword(String keyword) {
            this.keyword = keyword;
        }
    }

    /** @param planExpired 套餐是否已到期 */
    public record MerchantListItem(Long id, String name, String shopCode, BusinessMode businessMode, InventoryMode inventoryMode,
            Long planId, String planName, LocalDateTime planExpireAt, boolean planExpired, MerchantStatus status,
            LocalDateTime createdAt) {
    }

    /**
     * @param locationCount 门店 + 仓库数
     * @param productCount  商品数；商品模块上线前为 null
     */
    public record MerchantUsage(Integer locationCount, Integer productCount) {
    }

    /**
     * 平台操作记录。
     *
     * @param action 动作：APPLICATION_APPROVE、APPLICATION_REJECT、APPLICATION_RESUBMIT、MERCHANT_SUSPEND、MERCHANT_RESUME、
     *               MERCHANT_CHANGE_PLAN
     * @param detail 变更详情（JSON 文本）
     */
    public record AuditLogView(Long id, String actorType, Long actorId, String actorName, String action, String detail,
            LocalDateTime createdAt) {
    }

    public record MerchantDetail(Long id, String name, String shopCode, BusinessMode businessMode, InventoryMode inventoryMode,
            boolean inventoryModeLocked, boolean expressEnabled, boolean pickupEnabled, Long planId, String planName,
            Integer maxStores, Integer maxProducts, LocalDateTime planExpireAt, boolean planExpired, MerchantStatus status,
            String wxSubMchid, Long applicationId, LocalDateTime createdAt, MerchantUsage usage, List<AuditLogView> auditLogs) {
    }

    public record SuspendRequest(@Schema(description = "停用原因") @Size(max = 255, message = "最长 255 个字符") String reason) {
    }

    public record ChangePlanRequest(
            @Schema(description = "目标套餐") @NotNull(message = "不能为空") Long planId,
            @Schema(description = "新有效期至") @NotNull(message = "不能为空") LocalDateTime planExpireAt) {
    }

    // ---------- 商户设置（商户后台） ----------

    /**
     * 店铺设置：履约方式开关、库存模式（只能设置一次）和 plat_merchant_setting 的各项配置。
     *
     * @param planExpired 套餐是否已到期：到期后 C 端暂停营业，商户后台顶部提示「套餐已到期，请联系平台续期」
     */
    public record SettingsView(String name, String shopCode, BusinessMode businessMode, InventoryMode inventoryMode,
            boolean inventoryModeLocked, boolean expressEnabled, boolean pickupEnabled, String planName,
            LocalDateTime planExpireAt, boolean planExpired, Integer unpaidCancelMinutes,
            Integer autoConfirmDays, Integer pointsEarnPerYuan, Integer pointsPerYuan, Integer pointsMaxDeductRatio,
            Integer afterSaleDays, Integer pickupOverdueDays, Integer signedAutoConfirmDays) {
    }

    public record SettingsRequest(
            @Schema(description = "是否开启快递发货") @NotNull(message = "不能为空") Boolean expressEnabled,
            @Schema(description = "是否开启到店自提") @NotNull(message = "不能为空") Boolean pickupEnabled,
            @Schema(description = "库存模式：只能设置一次，设置后锁定；不传表示暂不设置") InventoryMode inventoryMode,
            @Schema(description = "未支付自动取消（分钟）") @NotNull(message = "不能为空") @Min(value = 1, message = "至少为 1")
            @Max(value = 1440, message = "不能超过 1440") Integer unpaidCancelMinutes,
            @Schema(description = "发货后自动确认收货（天）") @NotNull(message = "不能为空") @Min(value = 1, message = "至少为 1")
            @Max(value = 30, message = "不能超过 30") Integer autoConfirmDays,
            @Schema(description = "每实付 1 元得多少积分") @NotNull(message = "不能为空") @Min(value = 0, message = "不能小于 0")
            @Max(value = 1000, message = "不能超过 1000") Integer pointsEarnPerYuan,
            @Schema(description = "多少积分抵 1 元") @NotNull(message = "不能为空") @Min(value = 1, message = "至少为 1")
            @Max(value = 100000, message = "不能超过 100000") Integer pointsPerYuan,
            @Schema(description = "积分最多抵实付的百分比") @NotNull(message = "不能为空") @Min(value = 0, message = "不能小于 0")
            @Max(value = 100, message = "不能超过 100") Integer pointsMaxDeductRatio,
            @Schema(description = "确认收货 / 核销后可申请售后的天数") @NotNull(message = "不能为空") @Min(value = 0, message = "不能小于 0")
            @Max(value = 30, message = "不能超过 30") Integer afterSaleDays,
            @Schema(description = "超过取货日期多少天后标记超期未取") @NotNull(message = "不能为空") @Min(value = 0, message = "不能小于 0")
            @Max(value = 30, message = "不能超过 30") Integer pickupOverdueDays,
            @Schema(description = "全部包裹签收后多少天自动确认收货") @NotNull(message = "不能为空") @Min(value = 1, message = "至少为 1")
            @Max(value = 30, message = "不能超过 30") Integer signedAutoConfirmDays) {
    }

    // ---------- C 端店铺信息 ----------

    public record ShopView(String shopCode, String name, BusinessMode businessMode, boolean expressEnabled,
            boolean pickupEnabled, boolean setupCompleted, String logoUrl, String contactPhone, String contactAddress) {
    }
}
