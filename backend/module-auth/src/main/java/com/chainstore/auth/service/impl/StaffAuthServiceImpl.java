package com.chainstore.auth.service.impl;

import com.chainstore.auth.api.AuthErrorCode;
import com.chainstore.auth.bo.MerchantMembershipBO;
import com.chainstore.auth.api.StaffRole;
import com.chainstore.auth.convert.StaffConvert;
import com.chainstore.auth.dto.MeContextRspDTO;
import com.chainstore.auth.dto.MerchantOptionRspDTO;
import com.chainstore.auth.dto.MerchantSessionRspDTO;
import com.chainstore.auth.dto.PasswordChangeReqDTO;
import com.chainstore.auth.dto.StaffLoginRspDTO;
import com.chainstore.auth.enums.StaffStatus;
import com.chainstore.auth.internal.customer.SmsScene;
import com.chainstore.auth.internal.customer.VerificationCodeService;
import com.chainstore.auth.mapper.MerchantStaffMapper;
import com.chainstore.auth.mapper.StaffAccountMapper;
import com.chainstore.auth.model.MerchantStaff;
import com.chainstore.auth.model.StaffAccount;
import com.chainstore.auth.service.LoginFailureService;
import com.chainstore.auth.service.LoginTicketService;
import com.chainstore.auth.service.StaffAccountService;
import com.chainstore.auth.service.StaffAuthService;
import com.chainstore.auth.service.TokenRevocationService;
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

@Service
public class StaffAuthServiceImpl implements StaffAuthService {

    private final StaffAccountMapper accounts;
    private final MerchantStaffMapper staff;
    private final StaffAccountService accountService;
    private final VerificationCodeService codes;
    private final PasswordEncoder encoder;
    private final TokenService tokens;
    private final TokenRevocationService revocation;
    private final LoginTicketService tickets;
    private final LoginFailureService failures;
    private final MerchantApi merchants;
    private final LocationQueryApi locations;
    private final Duration tokenTtl;
    private final Clock clock;
    /** 账号不存在或没有密码时也做一次同样耗时的比对，避免通过响应时间探测账号 */
    private final String dummyHash;

    public StaffAuthServiceImpl(StaffAccountMapper accounts, MerchantStaffMapper staff, StaffAccountService accountService,
            VerificationCodeService codes, PasswordEncoder encoder, TokenService tokens, TokenRevocationService revocation,
            LoginTicketService tickets, LoginFailureService failures, MerchantApi merchants, LocationQueryApi locations,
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

    @Override
    public StaffLoginRspDTO loginByPassword(String phone, String password) {
        if (failures.isLocked(phone)) {
            throw new BizException(AuthErrorCode.STAFF_LOGIN_LOCKED, LoginFailureService.WINDOW.toMinutes());
        }
        StaffAccount account = accountService.findByPhone(phone);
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
    @Override
    public int sendLoginCode(String phone, String clientIp) {
        StaffAccount account = accountService.findByPhone(phone);
        if (account == null || account.getStatus() != StaffStatus.ACTIVE) {
            return 60;
        }
        return codes.send(SmsScene.STAFF_LOGIN, phone, clientIp);
    }

    @Override
    public StaffLoginRspDTO loginBySms(String phone, String code) {
        if (!codes.verify(SmsScene.STAFF_LOGIN, phone, code)) {
            throw new BizException(AuthErrorCode.SMS_CODE_INVALID);
        }
        StaffAccount account = accountService.findByPhone(phone);
        if (account == null) {
            throw new BizException(AuthErrorCode.SMS_CODE_INVALID);
        }
        return startLogin(account);
    }

    private StaffLoginRspDTO startLogin(StaffAccount account) {
        requireActive(account);
        boolean passwordSet = account.getPasswordHash() != null;
        List<MerchantMembershipBO> memberships = memberships(account.getId());
        List<MerchantOptionRspDTO> options = memberships.stream().map(MerchantMembershipBO::getOption).toList();
        if (memberships.size() == 1 && memberships.getFirst().getOption().isSelectable()) {
            return new StaffLoginRspDTO(null, passwordSet, options, issue(memberships.getFirst().getStaff(), passwordSet));
        }
        return new StaffLoginRspDTO(tickets.create(account.getId()), passwordSet, options, null);
    }

    // ---------- 登录第二步 / 切换商户 ----------

    @Override
    public MerchantSessionRspDTO selectMerchant(String ticket, long merchantId) {
        Long accountId = tickets.peek(ticket);
        if (accountId == null) {
            throw new BizException(AuthErrorCode.LOGIN_TICKET_INVALID);
        }
        StaffAccount account = accounts.selectById(accountId);
        requireActive(account);
        MerchantMembershipBO target = selectable(account.getId(), merchantId);
        tickets.consume(ticket);
        return issue(target.getStaff(), account.getPasswordHash() != null);
    }

    /** 已登录时切换到同一账号的另一个商户：签发新商户的 token，当前 token 作废。 */
    @Override
    public MerchantSessionRspDTO switchMerchant(Jwt current, long merchantId) {
        StaffAccess access = StaffContext.require();
        StaffAccount account = accounts.selectById(access.accountId());
        requireActive(account);
        MerchantMembershipBO target = selectable(account.getId(), merchantId);
        revocation.revokeToken(current.getId(), current.getExpiresAt());
        return issue(target.getStaff(), account.getPasswordHash() != null);
    }

    @Override
    public List<MerchantOptionRspDTO> myMerchants() {
        return memberships(StaffContext.require().accountId()).stream().map(MerchantMembershipBO::getOption).toList();
    }

    // ---------- 会话 ----------

    @Override
    public MerchantSessionRspDTO refresh(LoginUser user, Jwt current) {
        StaffAccess access = StaffContext.require();
        StaffAccount account = accounts.selectById(access.accountId());
        revocation.revokeToken(current.getId(), current.getExpiresAt());
        return issue(user.userId(), user.merchantId(), StaffRole.valueOf(access.role()), account.getPasswordHash() != null);
    }

    @Override
    public void logout(Jwt current) {
        revocation.revokeToken(current.getId(), current.getExpiresAt());
    }

    /**
     * 修改密码；账号还没有密码时（老板首次登录）不需要原密码。成功后该账号在所有商户的其他 token 全部作废，
     * 返回给当前会话的新 token。
     */
    @Override
    public MerchantSessionRspDTO changePassword(LoginUser user, PasswordChangeReqDTO request) {
        StaffAccess access = StaffContext.require();
        StaffAccount account = accounts.selectById(access.accountId());
        requireActive(account);
        if (account.getPasswordHash() != null) {
            if (request.getOldPassword() == null || request.getOldPassword().isEmpty()) {
                throw new BizException(AuthErrorCode.OLD_PASSWORD_REQUIRED);
            }
            if (failures.isLocked(account.getPhone())) {
                throw new BizException(AuthErrorCode.STAFF_LOGIN_LOCKED, LoginFailureService.WINDOW.toMinutes());
            }
            if (!encoder.matches(request.getOldPassword(), account.getPasswordHash())) {
                failures.recordFailure(account.getPhone());
                throw new BizException(AuthErrorCode.OLD_PASSWORD_WRONG);
            }
            failures.reset(account.getPhone());
        }
        StaffAccount update = new StaffAccount();
        update.setId(account.getId());
        update.setPasswordHash(encoder.encode(request.getNewPassword()));
        accounts.updateById(update);

        MerchantSessionRspDTO session = issue(user.userId(), user.merchantId(), StaffRole.valueOf(access.role()), true);
        revocation.revokeAccount(account.getId(), tokens.decoder(Realm.MERCHANT).decode(session.getToken()).getId());
        return session;
    }

    @Override
    public MeContextRspDTO context(LoginUser user) {
        StaffAccess access = StaffContext.require();
        StaffAccount account = accounts.selectById(access.accountId());
        MerchantInfo merchant = merchants.find(user.merchantId())
                .orElseThrow(() -> new BizException(CommonErrorCode.UNAUTHORIZED));
        List<LocationSummary> stores = access.allLocations() ? locations.listAll() : locations.findByIds(access.locationIds());
        StaffRole role = StaffRole.valueOf(access.role());
        return new MeContextRspDTO(
                StaffConvert.toMeMerchant(merchant),
                StaffConvert.toMeStaff(access.staffId(), account, role),
                account.getPasswordHash() != null,
                access.allLocations(),
                stores.stream().map(StaffConvert::toStore).toList(),
                access.permissions());
    }

    // ---------- 内部 ----------

    /** 账号所属的全部商户（含不可进入的，附原因），按加入时间排序。 */
    private List<MerchantMembershipBO> memberships(long accountId) {
        List<MerchantMembershipBO> result = new ArrayList<>();
        for (MerchantStaff member : staff.selectAllMerchantsOfAccount(accountId)) {
            Optional<MerchantInfo> found = merchants.find(member.getMerchantId());
            if (found.isEmpty()) {
                continue;
            }
            MerchantInfo merchant = found.get();
            String reason = null;
            if (merchant.status() != MerchantStatus.ACTIVE) {
                reason = "商户已被平台停用";
            } else if (member.getStatus() != StaffStatus.ACTIVE) {
                reason = "你在该商户的账号已停用";
            }
            result.add(new MerchantMembershipBO(member, StaffConvert.toOption(merchant, member.getRole(), reason)));
        }
        return result;
    }

    private MerchantMembershipBO selectable(long accountId, long merchantId) {
        MerchantMembershipBO target = memberships(accountId).stream()
                .filter(m -> m.getOption().getMerchantId() == merchantId).findFirst()
                .orElseThrow(() -> new BizException(AuthErrorCode.MERCHANT_NOT_SELECTABLE, "不是该商户的员工"));
        if (!target.getOption().isSelectable()) {
            throw new BizException(AuthErrorCode.MERCHANT_NOT_SELECTABLE, target.getOption().getReason());
        }
        return target;
    }

    private MerchantSessionRspDTO issue(MerchantStaff member, boolean passwordSet) {
        return issue(member.getId(), member.getMerchantId(), member.getRole(), passwordSet);
    }

    private MerchantSessionRspDTO issue(long staffId, long merchantId, StaffRole role, boolean passwordSet) {
        String token = tokens.issue(LoginUser.merchant(staffId, merchantId, role.name()));
        return new MerchantSessionRspDTO(token, LocalDateTime.now(clock).plus(tokenTtl), merchantId, role, passwordSet);
    }

    private static void requireActive(StaffAccount account) {
        if (account == null || account.getStatus() != StaffStatus.ACTIVE) {
            throw new BizException(AuthErrorCode.STAFF_ACCOUNT_DISABLED);
        }
    }
}
