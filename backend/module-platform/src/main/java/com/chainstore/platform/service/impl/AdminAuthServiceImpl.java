package com.chainstore.platform.service.impl;

import com.chainstore.common.error.BizException;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.SecurityProperties;
import com.chainstore.common.security.TokenService;
import com.chainstore.platform.api.PlatformErrorCode;
import com.chainstore.platform.config.PlatformProperties;
import com.chainstore.platform.convert.AdminAuthConvert;
import com.chainstore.platform.dto.PlatformLoginReqDTO;
import com.chainstore.platform.dto.PlatformLoginRspDTO;
import com.chainstore.platform.enums.EnableStatus;
import com.chainstore.platform.mapper.PlatAdminMapper;
import com.chainstore.platform.model.PlatAdmin;
import com.chainstore.platform.service.AdminAuthService;
import com.chainstore.platform.service.RateLimiter;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/** 平台管理员登录，以及启动时创建初始管理员。 */
@Service
public class AdminAuthServiceImpl implements AdminAuthService, ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminAuthServiceImpl.class);
    static final int MAX_FAILURES = 5;
    static final Duration LOCK_WINDOW = Duration.ofMinutes(15);
    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final String FAIL_KEY = "plat:login-fail:";

    private final PlatAdminMapper admins;
    private final PasswordEncoder encoder;
    private final TokenService tokens;
    private final RateLimiter limiter;
    private final PlatformProperties properties;
    private final Duration tokenTtl;
    private final Clock clock;
    /** 账号不存在时也做一次同样耗时的密码比对，避免通过响应时间探测账号是否存在 */
    private final String dummyHash;

    public AdminAuthServiceImpl(
            PlatAdminMapper admins,
            PasswordEncoder encoder,
            TokenService tokens,
            RateLimiter limiter,
            PlatformProperties properties,
            SecurityProperties security,
            Clock clock) {
        this.admins = admins;
        this.encoder = encoder;
        this.tokens = tokens;
        this.limiter = limiter;
        this.properties = properties;
        this.tokenTtl = security.jwt().platform().ttl();
        this.clock = clock;
        this.dummyHash = encoder.encode("not-a-real-password");
    }

    @Override
    public PlatformLoginRspDTO login(PlatformLoginReqDTO request) {
        String username = request.getUsername().trim();
        String failKey = FAIL_KEY + username.toLowerCase(Locale.ROOT);
        if (limiter.current(failKey) >= MAX_FAILURES) {
            throw new BizException(PlatformErrorCode.LOGIN_LOCKED, LOCK_WINDOW.toMinutes());
        }
        PlatAdmin admin = admins.selectByUsername(username);
        boolean passwordOk = encoder.matches(request.getPassword(), admin == null ? dummyHash : admin.getPasswordHash());
        if (admin == null || !passwordOk || admin.getStatus() != EnableStatus.ACTIVE) {
            limiter.increment(failKey, LOCK_WINDOW);
            throw new BizException(PlatformErrorCode.LOGIN_FAILED);
        }
        limiter.reset(failKey);
        String token = tokens.issue(LoginUser.platform(admin.getId()));
        return AdminAuthConvert.toLoginRsp(token, LocalDateTime.now(clock).plus(tokenTtl), admin);
    }

    /** 启动时：配置了初始管理员且该账号不存在就创建。已存在时不改它的密码。 */
    @Override
    public void run(ApplicationArguments args) {
        PlatformProperties.BootstrapAdmin bootstrap = properties.bootstrapAdmin();
        if (bootstrap == null || isBlank(bootstrap.username()) || isBlank(bootstrap.password())) {
            return;
        }
        if (bootstrap.password().length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException("chainstore.platform.bootstrap-admin.password 至少 " + MIN_PASSWORD_LENGTH + " 位");
        }
        String username = bootstrap.username().trim();
        if (admins.selectByUsername(username) != null) {
            return;
        }
        PlatAdmin admin = new PlatAdmin();
        admin.setUsername(username);
        admin.setPasswordHash(encoder.encode(bootstrap.password()));
        admin.setName(username);
        admin.setStatus(EnableStatus.ACTIVE);
        try {
            admins.insert(admin);
            log.info("已创建初始平台管理员 {}", username);
        } catch (DuplicateKeyException e) {
            // 多实例同时启动：唯一索引 username 兜底
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
