package com.chainstore.platform.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.chainstore.common.audit.AuditLogger;
import com.chainstore.common.error.BizException;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.storage.ObjectStorage;
import com.chainstore.common.storage.ObjectStorage.PresignedUpload;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.web.PageResult;
import com.chainstore.common.web.SortOrder;
import com.chainstore.platform.api.ApplicantPhoneVerifier;
import com.chainstore.platform.api.BusinessMode;
import com.chainstore.platform.api.InventoryMode;
import com.chainstore.platform.api.MerchantOpened;
import com.chainstore.platform.api.MerchantOpenedListener;
import com.chainstore.platform.api.MerchantStatus;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.api.SubMerchantAllocator;
import com.chainstore.platform.convert.ApplicationConvert;
import com.chainstore.platform.convert.MerchantSettingConvert;
import com.chainstore.platform.dto.ApplicationApproveReqDTO;
import com.chainstore.platform.dto.ApplicationApproveRspDTO;
import com.chainstore.platform.dto.ApplicationDetailRspDTO;
import com.chainstore.platform.dto.ApplicationListItemRspDTO;
import com.chainstore.platform.dto.ApplicationPageReqDTO;
import com.chainstore.platform.dto.ApplicationProgressRspDTO;
import com.chainstore.platform.dto.ApplicationSubmitReqDTO;
import com.chainstore.platform.dto.ApplicationSubmitRspDTO;
import com.chainstore.platform.enums.ApplicationStatus;
import com.chainstore.platform.mapper.MerchantApplicationMapper;
import com.chainstore.platform.mapper.MerchantMapper;
import com.chainstore.platform.mapper.MerchantSettingMapper;
import com.chainstore.platform.mapper.PlatAdminMapper;
import com.chainstore.platform.model.Merchant;
import com.chainstore.platform.model.MerchantApplication;
import com.chainstore.platform.model.Plan;
import com.chainstore.platform.model.PlatAdmin;
import com.chainstore.platform.service.ApplicationService;
import com.chainstore.platform.service.PlanService;
import com.chainstore.platform.service.RateLimiter;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 入驻申请实现：提交 / 进度查询（免登录），平台审核通过 / 驳回。 */
@Service
public class ApplicationServiceImpl implements ApplicationService {

    private static final Map<String, String> SORT_COLUMNS = Map.of("createdAt", "created_at", "id", "id");
    private static final Map<String, String> LICENSE_TYPES = Map.of(
            "image/jpeg", "jpg", "image/png", "png", "application/pdf", "pdf");
    /** 与 {@link #licenseUploadUrl} 生成的 key 一致；提交的 key 必须是这个形状，不能指向桶里的其他文件 */
    private static final Pattern LICENSE_KEY = Pattern.compile("license/[0-9a-f]{32}/\\d{8}\\.(jpg|png|pdf)");
    private static final Duration UPLOAD_TTL = Duration.ofMinutes(10);
    private static final Duration VIEW_TTL = Duration.ofMinutes(15);
    /** 去掉了容易看错的字符（0/o、1/l/i） */
    private static final String SHOP_CODE_CHARS = "abcdefghjkmnpqrstuvwxyz23456789";
    private static final int SHOP_CODE_LENGTH = 8;
    private static final int SHOP_CODE_ATTEMPTS = 5;

    private final MerchantApplicationMapper applications;
    private final MerchantMapper merchants;
    private final MerchantSettingMapper settings;
    private final PlatAdminMapper admins;
    private final PlanService plans;
    private final List<MerchantOpenedListener> openedListeners;
    private final SubMerchantAllocator subMerchants;
    private final ApplicantPhoneVerifier phoneVerifier;
    private final AuditLogger audit;
    private final RateLimiter limiter;
    private final ObjectProvider<ObjectStorage> storage;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public ApplicationServiceImpl(
            MerchantApplicationMapper applications,
            MerchantMapper merchants,
            MerchantSettingMapper settings,
            PlatAdminMapper admins,
            PlanService plans,
            List<MerchantOpenedListener> openedListeners,
            SubMerchantAllocator subMerchants,
            ApplicantPhoneVerifier phoneVerifier,
            AuditLogger audit,
            RateLimiter limiter,
            ObjectProvider<ObjectStorage> storage,
            Clock clock) {
        this.applications = applications;
        this.merchants = merchants;
        this.settings = settings;
        this.admins = admins;
        this.plans = plans;
        this.openedListeners = openedListeners;
        this.subMerchants = subMerchants;
        this.phoneVerifier = phoneVerifier;
        this.audit = audit;
        this.limiter = limiter;
        this.storage = storage;
        this.clock = clock;
    }

    // ---------- 免登录：申请人 ----------

    /**
     * 营业执照直传地址（私有桶）。key 由后端生成，以 128 位随机数开头，猜不到也不会重名。
     * 文件大小参与签名：上传的内容必须正好是声明的大小（上限 10MB，由请求校验），否则对象存储拒绝。
     */
    @Override
    public PresignedUpload licenseUploadUrl(String contentType, long size, String clientIp) {
        String extension = LICENSE_TYPES.get(contentType);
        if (extension == null) {
            throw new BizException(PlatformErrorCode.LICENSE_FILE_TYPE_INVALID);
        }
        ObjectStorage objectStorage = storage.getIfAvailable();
        if (objectStorage == null) {
            throw new BizException(PlatformErrorCode.STORAGE_UNAVAILABLE);
        }
        // 粗粒度的上限，防止被刷：经过反向代理时 clientIp 是代理的地址，相当于全站每小时 300 次
        if (!limiter.tryAcquire("plat:apply:upload:" + clientIp, 300, Duration.ofHours(1))) {
            throw new BizException(PlatformErrorCode.TOO_MANY_REQUESTS);
        }
        byte[] prefix = new byte[16];
        random.nextBytes(prefix);
        String key = "license/" + HexFormat.of().formatHex(prefix) + "/"
                + LocalDateTime.now(clock).format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "." + extension;
        return objectStorage.presignUpload(ObjectStorage.Bucket.PRIVATE, key, contentType, size, UPLOAD_TTL);
    }

    /**
     * 提交入驻申请。同一手机号有待审核的申请时拒绝；最近一条是已驳回时，在原记录上改回待审核（重新提交）。
     */
    @Override
    @Transactional
    public ApplicationSubmitRspDTO submit(ApplicationSubmitReqDTO request) {
        String phone = request.getContactPhone();
        // 同一手机号 5 秒内只处理一次（挡住连点和并发重复提交），每小时最多 10 次
        if (!limiter.tryAcquire("plat:apply:once:" + phone, 1, Duration.ofSeconds(5))
                || !limiter.tryAcquire("plat:apply:hour:" + phone, 10, Duration.ofHours(1))) {
            throw new BizException(PlatformErrorCode.TOO_MANY_REQUESTS);
        }
        String licenseFileKey = checkedLicenseKey(request.getLicenseFileKey());

        MerchantApplication latest = applications.selectLatestByPhone(phone);
        if (latest != null && latest.getStatus() == ApplicationStatus.PENDING) {
            throw new BizException(PlatformErrorCode.APPLICATION_PENDING_EXISTS);
        }
        if (latest != null && latest.getStatus() == ApplicationStatus.REJECTED) {
            int updated = applications.resubmitRejected(
                    latest.getId(),
                    request.getCompanyName().trim(),
                    request.getLicenseNo(),
                    licenseFileKey,
                    request.getContactName().trim(),
                    request.getShopName().trim(),
                    request.getBusinessMode(),
                    LocalDateTime.now(clock),
                    currentUserId());
            if (updated == 0) {
                throw new BizException(PlatformErrorCode.APPLICATION_PENDING_EXISTS);
            }
            // 上一次的驳回原因留在审计日志里（data-model 自审记录：不单独建历史表）
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("previousRejectReason", latest.getRejectReason());
            audit.record("APPLICATION_RESUBMIT", TARGET_APPLICATION, latest.getId(), detail);
            return ApplicationSubmitRspDTO.builder()
                    .id(latest.getId())
                    .status(ApplicationStatus.PENDING)
                    .resubmitted(true)
                    .build();
        }

        MerchantApplication application = ApplicationConvert.toNewEntity(request, licenseFileKey);
        applications.insert(application);
        return ApplicationSubmitRspDTO.builder()
                .id(application.getId())
                .status(ApplicationStatus.PENDING)
                .resubmitted(false)
                .build();
    }

    /** 给申请人发查询进度用的短信验证码。不管这个手机号有没有申请都发，不泄露"谁申请过"。 */
    @Override
    public int sendProgressCode(String phone, String clientIp) {
        return phoneVerifier.sendCode(phone, clientIp);
    }

    /**
     * 申请人查最近一次申请的进度。必须先通过短信验证码：证明是这个手机号的主人，才返回申请资料；
     * 被驳回的申请带出上次填写的内容，供修改后重新提交。
     */
    @Override
    public ApplicationProgressRspDTO progress(String phone, String code) {
        if (!limiter.tryAcquire("plat:apply:query:" + phone, 20, Duration.ofHours(1))) {
            throw new BizException(PlatformErrorCode.TOO_MANY_REQUESTS);
        }
        phoneVerifier.verify(phone, code);
        MerchantApplication latest = applications.selectLatestByPhone(phone);
        if (latest == null) {
            throw new BizException(PlatformErrorCode.APPLICATION_NOT_FOUND);
        }
        Merchant merchant = latest.getMerchantId() == null ? null : merchants.selectById(latest.getMerchantId());
        Plan plan = merchant == null || merchant.getPlanId() == null
                ? null
                : plans.byIds(List.of(merchant.getPlanId())).get(merchant.getPlanId());
        return ApplicationConvert.toProgressRsp(latest, merchant, plan);
    }

    // ---------- 平台后台 ----------

    @Override
    public PageResult<ApplicationListItemRspDTO> page(ApplicationPageReqDTO query) {
        String keyword = query.getKeyword() == null ? "" : query.getKeyword().trim();
        IPage<MerchantApplication> page = applications.selectApplicationPage(
                query.toPage(SORT_COLUMNS, SortOrder.desc("id")),
                query.getStatus(),
                query.getBusinessMode(),
                keyword.isEmpty() ? null : keyword);
        return PageResult.of(page, ApplicationConvert::toListItemRsp);
    }

    @Override
    public ApplicationDetailRspDTO detail(long id) {
        MerchantApplication application = require(id);
        ObjectStorage objectStorage = storage.getIfAvailable();
        String licenseUrl = application.getLicenseFileKey() == null || objectStorage == null ? null
                : objectStorage.presignDownload(ObjectStorage.Bucket.PRIVATE, application.getLicenseFileKey(), VIEW_TTL);
        PlatAdmin reviewer = application.getReviewedBy() == null ? null : admins.selectById(application.getReviewedBy());
        Merchant merchant = application.getMerchantId() == null ? null : merchants.selectById(application.getMerchantId());
        return ApplicationConvert.toDetailRsp(application, licenseUrl, reviewer, merchant);
    }

    /**
     * 审核通过：一个事务里创建商户（唯一 shopCode、子商户号）、商户配置、默认门店（单店）和老板账号，并记审计日志。
     * 并发 / 重复审核靠"只更新待审核的记录"挡住，第二个请求得到"已审核"。
     */
    @Override
    @Transactional
    public ApplicationApproveRspDTO approve(long id, ApplicationApproveReqDTO request) {
        Plan plan = plans.requireAssignable(request.getPlanId());
        LocalDateTime now = LocalDateTime.now(clock);
        if (!request.getPlanExpireAt().isAfter(now)) {
            throw new BizException(PlatformErrorCode.PLAN_EXPIRE_AT_INVALID);
        }
        review(id, ApplicationStatus.APPROVED, null, now);
        MerchantApplication application = applications.selectById(id);

        Merchant merchant = createMerchant(application, plan, request.getPlanExpireAt());
        long merchantId = merchant.getId();
        settings.insert(MerchantSettingConvert.defaultSetting(merchantId));
        // 门店、员工是别的模块的商户业务表：在新商户的上下文里通知各模块初始化自己的数据（同一事务，失败一起回滚）
        MerchantOpened opened = new MerchantOpened(merchantId, merchant.getShopCode(), merchant.getName(),
                application.getBusinessMode(), application.getContactPhone(), application.getContactName());
        MerchantContext.runAs(merchantId, () -> openedListeners.forEach(listener -> listener.onMerchantOpened(opened)));
        applications.updateMerchantId(id, merchantId, now, currentUserId());

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("merchantId", Long.toString(merchantId));
        detail.put("shopCode", merchant.getShopCode());
        detail.put("planId", Long.toString(plan.getId()));
        detail.put("planName", plan.getName());
        detail.put("planExpireAt", request.getPlanExpireAt().toString());
        detail.put("wxSubMchid", merchant.getWxSubMchid());
        audit.record("APPLICATION_APPROVE", TARGET_APPLICATION, id, detail);
        return ApplicationApproveRspDTO.builder()
                .merchantId(merchantId)
                .shopCode(merchant.getShopCode())
                .build();
    }

    @Override
    @Transactional
    public void reject(long id, String reason) {
        String trimmed = reason.trim();
        review(id, ApplicationStatus.REJECTED, trimmed, LocalDateTime.now(clock));
        audit.record("APPLICATION_REJECT", TARGET_APPLICATION, id, Map.of("reason", trimmed));
    }

    /** 把待审核的申请改成审核结果；不是待审核（包括别人刚审过）时报错。 */
    private void review(long id, ApplicationStatus result, String rejectReason, LocalDateTime now) {
        Long actorId = currentUserId();
        int updated = applications.reviewPending(id, result, rejectReason, actorId, now, now, actorId);
        if (updated == 0) {
            require(id);
            throw new BizException(PlatformErrorCode.APPLICATION_ALREADY_REVIEWED);
        }
    }

    private Merchant createMerchant(MerchantApplication application, Plan plan, LocalDateTime planExpireAt) {
        boolean single = application.getBusinessMode() == BusinessMode.SINGLE;
        for (int attempt = 1; ; attempt++) {
            Merchant merchant = new Merchant();
            merchant.setShopCode(randomShopCode());
            merchant.setName(application.getShopName());
            merchant.setBusinessMode(application.getBusinessMode());
            // 单店固定独立库存并立即锁定；连锁先按独立库存，由老板在店铺设置里选定一次后锁定
            merchant.setInventoryMode(InventoryMode.PER_STORE);
            merchant.setInventoryModeLocked(single);
            merchant.setExpressEnabled(false);
            merchant.setPickupEnabled(false);
            merchant.setPlanId(plan.getId());
            merchant.setPlanExpireAt(planExpireAt);
            merchant.setStatus(MerchantStatus.ACTIVE);
            merchant.setWxSubMchid(subMerchants.allocate(merchant.getShopCode()));
            merchant.setApplicationId(application.getId());
            try {
                merchants.insert(merchant);
                return merchant;
            } catch (DuplicateKeyException e) {
                // shopCode 撞了已有店铺（唯一索引兜底）：换一个再试
                if (attempt >= SHOP_CODE_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    private String randomShopCode() {
        StringBuilder code = new StringBuilder(SHOP_CODE_LENGTH);
        for (int i = 0; i < SHOP_CODE_LENGTH; i++) {
            code.append(SHOP_CODE_CHARS.charAt(random.nextInt(SHOP_CODE_CHARS.length())));
        }
        return code.toString();
    }

    /** 文件服务可用时营业执照必填，且必须是本接口签发的 key；不可用时（本地开发）不收文件。 */
    private String checkedLicenseKey(String key) {
        if (storage.getIfAvailable() == null) {
            return null;
        }
        if (key == null || !LICENSE_KEY.matcher(key).matches()) {
            throw new BizException(PlatformErrorCode.LICENSE_FILE_INVALID);
        }
        return key;
    }

    private MerchantApplication require(long id) {
        MerchantApplication application = applications.selectById(id);
        if (application == null) {
            throw new BizException(PlatformErrorCode.APPLICATION_NOT_FOUND);
        }
        return application;
    }

    private static Long currentUserId() {
        return LoginUser.current().map(LoginUser::userId).orElse(null);
    }
}
