package com.chainstore.auth.internal.staff;

import com.chainstore.auth.api.AuthErrorCode;
import com.chainstore.auth.api.StaffRole;
import com.chainstore.auth.internal.MerchantStaff;
import com.chainstore.auth.internal.MerchantStaffMapper;
import com.chainstore.auth.internal.StaffAccount;
import com.chainstore.auth.internal.StaffAccountMapper;
import com.chainstore.auth.internal.StaffAccountService;
import com.chainstore.auth.internal.customer.SmsScene;
import com.chainstore.auth.internal.customer.VerificationCodeService;
import com.chainstore.auth.internal.staff.StaffDtos.ChangePasswordRequest;
import com.chainstore.auth.internal.staff.StaffDtos.LoginResult;
import com.chainstore.auth.internal.staff.StaffDtos.MeContext;
import com.chainstore.auth.internal.staff.StaffDtos.MerchantOption;
import com.chainstore.auth.internal.staff.StaffDtos.MerchantSession;
import com.chainstore.auth.internal.staff.StaffDtos.MerchantView;
import com.chainstore.auth.internal.staff.StaffDtos.StaffView;
import com.chainstore.auth.internal.staff.StaffDtos.StoreView;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.Realm;
import com.chainstore.common.security.SecurityProperties;
import com.chainstore.common.security.StaffAccess;
import com.chainstore.common.security.StaffContext;
import com.chainstore.common.security.TokenService;
import com.chainstore.platform.api.MerchantApi;
import com.chainstore.platform.api.MerchantInfo;
import com.chainstore.platform.api.MerchantStatus;
import com.chainstore.store.api.LocationQueryApi;
import com.chainstore.store.api.LocationSummary;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/**
 * 商户后台登录（F2）。两步：
 * <ol>
 *   <li>手机号 + 密码，或手机号 + 短信验证码 → 列出该账号所属的商户，并给一个 10 分钟有效的选择凭证；
 *       只属于一个可进入的商户时直接签发 token；</li>
 *   <li>用凭证选择商户 → 签发该商户的 token（含 merchantId、员工 ID、角色）。</li>
 * </ol>
 * 入驻审核通过时创建的老板账号没有密码，只能先用验证码登录，再设置密码。
 * 套餐到期的商户可以登录（提示续期）；被平台停用的商户不能进入。
 */
@Service
class StaffAuthService {

    static final String ACTIVE = "ACTIVE";

    private final StaffAccountMapper accounts;
    private final MerchantStaffMapper staff;
    private final StaffAccountService accountService;
    private final VerificationCodeService codes;
    private final PasswordEncoder encoder;
    private final TokenService tokens;
    private final TokenRevocation revocation;
    private final LoginTicketStore tickets;
    private final LoginFailureCounter failures;
    private final MerchantApi merchants;
    private final LocationQueryApi locations;
    private final Duration tokenTtl;
    private final Clock clock;
    /** 账号不存在或没有密码时也做一次同样耗时的比对，避免通过响应时间探测账号 */
    private final String dummyHash;

    StaffAuthService(StaffAccountMapper accounts, MerchantStaffMapper staff, StaffAccountService accountService,
            VerificationCodeService codes, PasswordEncoder encoder, TokenService tokens, TokenRevocation revocation,
            LoginTicketStore tickets, LoginFailureCounter failures, MerchantApi merchants, LocationQueryApi locations,
            SecurityProperties security, Clock clock) {
        this.accounts = accounts;
        this.staff = staff;
        this.accountService = accountService;
        this.codes = codes;
        this.encoder = encoder;
        this.tokens = tokens;
        this.revocation = revocation;
        this.tickets = tickets;
        this.failures = failures;
        this.merchants = merchants;
        this.locations = locations;
        this.tokenTtl = security.jwt().merchant().ttl();
        this.clock = clock;
        this.dummyHash = encoder.encode("not-a-real-password");
    }

    // ---------- 登录第一步 ----------

    LoginResult loginByPassword(String phone, String password) {
        if (failures.isLocked(phone)) {
            throw new BizException(AuthErrorCode.STAFF_LOGIN_LOCKED, LoginFailureCounter.WINDOW.toMinutes());
        }
        StaffAccount account = accountService.findAccount(phone);
        String hash = account == null ? null : account.getPasswordHash();
        boolean ok = encoder.matches(password, hash == null ? dummyHash : hash) && hash != null;
        if (!ok) {
            failures.recordFailure(phone);
            throw new BizException(AuthErrorCode.STAFF_LOGIN_FAILED);
        }
        failures.reset(phone);
        return startLogin(account);
    }

    /**
     * 发送登录验证码。手机号不是员工账号（或账号已停用）时不发送，但返回同样的结果，不暴露手机号是否注册。
     */
    int sendLoginCode(String phone, String clientIp) {
        StaffAccount account = accountService.findAccount(phone);
        if (account == null || !ACTIVE.equals(account.getStatus())) {
            return 60;
        }
        return codes.send(SmsScene.STAFF_LOGIN, phone, clientIp);
    }

    LoginResult loginBySms(String phone, String code) {
        if (!codes.verify(SmsScene.STAFF_LOGIN, phone, code)) {
            throw new BizException(AuthErrorCode.SMS_CODE_INVALID);
        }
        StaffAccount account = accountService.findAccount(phone);
        if (account == null) {
            throw new BizException(AuthErrorCode.SMS_CODE_INVALID);
        }
        return startLogin(account);
    }

    private LoginResult startLogin(StaffAccount account) {
        requireActive(account);
        boolean passwordSet = account.getPasswordHash() != null;
        List<Membership> memberships = memberships(account.getId());
        List<MerchantOption> options = memberships.stream().map(Membership::option).toList();
        if (memberships.size() == 1 && memberships.getFirst().option().selectable()) {
            return new LoginResult(null, passwordSet, options, issue(memberships.getFirst().staff(), passwordSet));
        }
        return new LoginResult(tickets.create(account.getId()), passwordSet, options, null);
    }

    // ---------- 登录第二步 / 切换商户 ----------

    MerchantSession selectMerchant(String ticket, long merchantId) {
        Long accountId = tickets.peek(ticket);
        if (accountId == null) {
            throw new BizException(AuthErrorCode.LOGIN_TICKET_INVALID);
        }
        StaffAccount account = accounts.selectById(accountId);
        requireActive(account);
        Membership target = selectable(account.getId(), merchantId);
        tickets.consume(ticket);
        return issue(target.staff(), account.getPasswordHash() != null);
    }

    /** 已登录时切换到同一账号的另一个商户：签发新商户的 token，当前 token 作废。 */
    MerchantSession switchMerchant(Jwt current, long merchantId) {
        StaffAccess access = StaffContext.require();
        StaffAccount account = accounts.selectById(access.accountId());
        requireActive(account);
        Membership target = selectable(account.getId(), merchantId);
        revocation.revokeToken(current.getId(), current.getExpiresAt());
        return issue(target.staff(), account.getPasswordHash() != null);
    }

    List<MerchantOption> myMerchants() {
        return memberships(StaffContext.require().accountId()).stream().map(Membership::option).toList();
    }

    // ---------- 会话 ----------

    MerchantSession refresh(LoginUser user, Jwt current) {
        StaffAccess access = StaffContext.require();
        StaffAccount account = accounts.selectById(access.accountId());
        revocation.revokeToken(current.getId(), current.getExpiresAt());
        return issue(user.userId(), user.merchantId(), StaffRole.valueOf(access.role()), account.getPasswordHash() != null);
    }

    void logout(Jwt current) {
        revocation.revokeToken(current.getId(), current.getExpiresAt());
    }

    /**
     * 修改密码；账号还没有密码时（老板首次登录）不需要原密码。成功后该账号在所有商户的其他 token 全部作废，
     * 返回给当前会话的新 token。
     */
    MerchantSession changePassword(LoginUser user, ChangePasswordRequest request) {
        StaffAccess access = StaffContext.require();
        StaffAccount account = accounts.selectById(access.accountId());
        requireActive(account);
        if (account.getPasswordHash() != null) {
            if (request.oldPassword() == null || request.oldPassword().isEmpty()) {
                throw new BizException(AuthErrorCode.OLD_PASSWORD_REQUIRED);
            }
            if (failures.isLocked(account.getPhone())) {
                throw new BizException(AuthErrorCode.STAFF_LOGIN_LOCKED, LoginFailureCounter.WINDOW.toMinutes());
            }
            if (!encoder.matches(request.oldPassword(), account.getPasswordHash())) {
                failures.recordFailure(account.getPhone());
                throw new BizException(AuthErrorCode.OLD_PASSWORD_WRONG);
            }
            failures.reset(account.getPhone());
        }
        StaffAccount update = new StaffAccount();
        update.setId(account.getId());
        update.setPasswordHash(encoder.encode(request.newPassword()));
        accounts.updateById(update);

        MerchantSession session = issue(user.userId(), user.merchantId(), StaffRole.valueOf(access.role()), true);
        revocation.revokeAccount(account.getId(), tokens.decoder(Realm.MERCHANT).decode(session.token()).getId());
        return session;
    }

    MeContext context(LoginUser user) {
        StaffAccess access = StaffContext.require();
        StaffAccount account = accounts.selectById(access.accountId());
        MerchantInfo merchant = merchants.find(user.merchantId())
                .orElseThrow(() -> new BizException(CommonErrorCode.UNAUTHORIZED));
        List<LocationSummary> stores = access.allLocations() ? locations.listAll() : locations.findByIds(access.locationIds());
        StaffRole role = StaffRole.valueOf(access.role());
        return new MeContext(
                new MerchantView(merchant.id(), merchant.shopCode(), merchant.name(), merchant.businessMode(),
                        merchant.inventoryMode(), merchant.status(), merchant.planExpireAt(), planExpired(merchant)),
                new StaffView(access.staffId(), account.getName(), maskPhone(account.getPhone()), role),
                account.getPasswordHash() != null,
                access.allLocations(),
                stores.stream().map(StaffAuthService::toStoreView).toList(),
                access.permissions());
    }

    // ---------- 内部 ----------

    private record Membership(MerchantStaff staff, MerchantOption option) {
    }

    /** 账号所属的全部商户（含不可进入的，附原因），按加入时间排序。 */
    private List<Membership> memberships(long accountId) {
        List<Membership> result = new ArrayList<>();
        for (MerchantStaff member : staff.selectAllMerchantsOfAccount(accountId)) {
            Optional<MerchantInfo> found = merchants.find(member.getMerchantId());
            if (found.isEmpty()) {
                continue;
            }
            MerchantInfo merchant = found.get();
            String reason = null;
            if (merchant.status() != MerchantStatus.ACTIVE) {
                reason = "商户已被平台停用";
            } else if (!ACTIVE.equals(member.getStatus())) {
                reason = "你在该商户的账号已停用";
            }
            result.add(new Membership(member, new MerchantOption(merchant.id(), merchant.shopCode(), merchant.name(),
                    StaffRole.valueOf(member.getRole()), reason == null, reason, planExpired(merchant))));
        }
        return result;
    }

    private Membership selectable(long accountId, long merchantId) {
        Membership target = memberships(accountId).stream()
                .filter(m -> m.option().merchantId() == merchantId).findFirst()
                .orElseThrow(() -> new BizException(AuthErrorCode.MERCHANT_NOT_SELECTABLE, "不是该商户的员工"));
        if (!target.option().selectable()) {
            throw new BizException(AuthErrorCode.MERCHANT_NOT_SELECTABLE, target.option().reason());
        }
        return target;
    }

    private MerchantSession issue(MerchantStaff member, boolean passwordSet) {
        return issue(member.getId(), member.getMerchantId(), StaffRole.valueOf(member.getRole()), passwordSet);
    }

    private MerchantSession issue(long staffId, long merchantId, StaffRole role, boolean passwordSet) {
        String token = tokens.issue(LoginUser.merchant(staffId, merchantId, role.name()));
        return new MerchantSession(token, LocalDateTime.now(clock).plus(tokenTtl), merchantId, role, passwordSet);
    }

    private static void requireActive(StaffAccount account) {
        if (account == null || !ACTIVE.equals(account.getStatus())) {
            throw new BizException(AuthErrorCode.STAFF_ACCOUNT_DISABLED);
        }
    }

    /** 套餐到期：状态正常但已不可用。 */
    private static boolean planExpired(MerchantInfo merchant) {
        return merchant.status() == MerchantStatus.ACTIVE && !merchant.available();
    }

    static StoreView toStoreView(LocationSummary location) {
        return new StoreView(location.id(), location.name(), location.code(), location.type(), location.status());
    }

    static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return "****";
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
