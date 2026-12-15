package com.chainstore.app.config;

import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.TokenService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 仅 {@code dev} profile：登录功能（F1 / F2）做完之前，启动时在日志里打印三端各一个测试 token，方便在 Swagger 里试示例接口。
 * 登录功能合并后删除。
 */
@Component
@Profile("dev")
class DevTokenPrinter implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevTokenPrinter.class);
    private final TokenService tokens;

    DevTokenPrinter(TokenService tokens) {
        this.tokens = tokens;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("""

                ===== 开发用测试 token（仅 dev profile）=====
                平台   : {}
                商户 A : {}  (merchantId=1001)
                商户 B : {}  (merchantId=1002)
                顾客   : {}
                ============================================""",
                tokens.issue(LoginUser.platform(1L)),
                tokens.issue(LoginUser.merchant(1L, 1001L, "OWNER")),
                tokens.issue(LoginUser.merchant(2L, 1002L, "OWNER")),
                tokens.issue(LoginUser.customer(1L)));
    }
}
