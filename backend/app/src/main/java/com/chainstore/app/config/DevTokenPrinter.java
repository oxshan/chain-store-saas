package com.chainstore.app.config;

import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.TokenService;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 仅 {@code dev} profile：商户后台登录（F2）、顾客登录（F4）做完之前，启动时在日志里打印测试 token，方便在 Swagger 里试接口。
 * 平台后台已有登录接口，不再打印平台 token。对应的登录功能合并后删除。
 *
 * <p>商户 token 只对真实存在且正常营业的商户有效：先在平台后台审核通过一个入驻申请，
 * 再把商户 ID 配到 {@code chainstore.dev.merchant-ids}（环境变量 {@code DEV_MERCHANT_IDS}，逗号分隔）。
 */
@Component
@Profile("dev")
class DevTokenPrinter implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevTokenPrinter.class);
    private final TokenService tokens;
    private final List<Long> merchantIds;

    DevTokenPrinter(TokenService tokens, @Value("${chainstore.dev.merchant-ids:}") List<Long> merchantIds) {
        this.tokens = tokens;
        this.merchantIds = merchantIds;
    }

    @Override
    public void run(ApplicationArguments args) {
        StringBuilder text = new StringBuilder("\n\n===== 开发用测试 token（仅 dev profile）=====\n");
        for (Long merchantId : merchantIds) {
            text.append("商户 ").append(merchantId).append("（OWNER）: ")
                    .append(tokens.issue(LoginUser.merchant(1L, merchantId, "OWNER"))).append('\n');
        }
        if (merchantIds.isEmpty()) {
            text.append("商户: 未配置 DEV_MERCHANT_IDS（先在平台后台审核通过一个入驻申请，再填它的商户 ID）\n");
        }
        text.append("顾客: ").append(tokens.issue(LoginUser.customer(1L))).append('\n');
        text.append("============================================");
        log.info("{}", text);
    }
}
