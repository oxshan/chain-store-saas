package com.chainstore.app.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.customer.CustomerTestSupport;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.PointsApi;
import com.chainstore.member.service.MemberJoinService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/** C 端：登录即入会、我的会员信息与积分明细，不同店铺的积分互不相通（F8）。 */
class MallMemberTest extends CustomerTestSupport {

    private static final long A = 8301L;
    private static final long B = 8302L;

    @Autowired
    MemberJoinService joinService;
    @Autowired
    PointsApi pointsApi;
    @Autowired
    TransactionTemplate tx;

    String shopA;
    String shopB;

    @BeforeEach
    void shops() {
        jdbc.sql("DELETE FROM mbr_points_ledger WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mbr_member WHERE merchant_id IN (?, ?)").params(A, B).update();
        shopA = createShop(A, "ACTIVE");
        shopB = createShop(B, "ACTIVE");
    }

    /** 把这个顾客登录产生、还没处理过的登录事件交给会员模块（代替 RocketMQ 投递，消息体与 outbox 里的一致）。 */
    private void deliverLoginEvents(long customerId) {
        List<String> payloads = jdbc.sql("SELECT payload FROM sys_mq_outbox WHERE topic = 'customer-logged-in-shop' "
                        + "AND payload->>'$.customerId' = ? ORDER BY id")
                .param(Long.toString(customerId)).query(String.class).list();
        assertThat(payloads).isNotEmpty();
        payloads.forEach(joinService::onLoginEvent);
    }

    private long memberId(long merchantId, long customerId) {
        return jdbc.sql("SELECT id FROM mbr_member WHERE merchant_id = ? AND customer_id = ?").params(merchantId, customerId)
                .query(Long.class).single();
    }

    @Test
    void loggingInToAShopMakesTheCustomerItsMemberAndPointsStaySeparatePerShop() throws Exception {
        String phone = newPhone();
        Session session = login(shopA, phone);

        // 消息还没消费到：不是会员，返回 null，也不自动建
        mvc.perform(get(mall(shopA, "/me/member")).header("Authorization", session.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").value(nullValue()));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_member WHERE customer_id = ?").param(session.customerId())
                .query(Long.class).single()).isZero();

        deliverLoginEvents(session.customerId());
        long inA = memberId(A, session.customerId());
        assertThat(jdbc.sql("SELECT phone_last4 FROM mbr_member WHERE id = ?").param(inA).query(String.class).single())
                .isEqualTo(phone.substring(phone.length() - 4));
        mvc.perform(get(mall(shopA, "/me/member")).header("Authorization", session.bearer()))
                .andExpect(jsonPath("$.data.id").value(Long.toString(inA)))
                .andExpect(jsonPath("$.data.pointsBalance").value(0))
                .andExpect(jsonPath("$.data.joinedAt").isNotEmpty());
        // 还没在 B 店登录过：不是 B 的会员
        mvc.perform(get(mall(shopB, "/me/member")).header("Authorization", session.bearer()))
                .andExpect(jsonPath("$.data").value(nullValue()));

        // 在 B 店登录（同一个平台账号）→ 成为 B 的会员，和 A 是两个会员
        clock.advance(Duration.ofSeconds(61)); // 同一手机号 60 秒只能发一次验证码
        login(shopB, phone);
        deliverLoginEvents(session.customerId());
        long inB = memberId(B, session.customerId());
        assertThat(inB).isNotEqualTo(inA);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_member WHERE customer_id = ?").param(session.customerId())
                .query(Long.class).single()).isEqualTo(2);

        MerchantContext.runAs(A, () -> tx.executeWithoutResult(s -> pointsApi.earn(inA, 88_800, "PAY-MALL-1")));

        mvc.perform(get(mall(shopA, "/me/member")).header("Authorization", session.bearer()))
                .andExpect(jsonPath("$.data.pointsBalance").value(888))
                .andExpect(jsonPath("$.data.totalPaidAmount").value(88_800))
                .andExpect(jsonPath("$.data.orderCount").value(1));
        mvc.perform(get(mall(shopB, "/me/member")).header("Authorization", session.bearer()))
                .andExpect(jsonPath("$.data.id").value(Long.toString(inB)))
                .andExpect(jsonPath("$.data.pointsBalance").value(0));
        mvc.perform(get(mall(shopB, "/me/points-ledger")).header("Authorization", session.bearer()))
                .andExpect(jsonPath("$.data.list.length()").value(0))
                .andExpect(jsonPath("$.data.hasMore").value(false));
    }

    @Test
    void pointsLedgerIsCursorPagedNewestFirstAndHidesZeroEntries() throws Exception {
        Session session = login(shopA, newPhone());
        deliverLoginEvents(session.customerId());
        long memberId = memberId(A, session.customerId());
        MerchantContext.runAs(A, () -> tx.executeWithoutResult(s -> {
            pointsApi.earn(memberId, 10_000, "PAY-P-1");   // +100
            pointsApi.earn(memberId, 50, "PAY-P-2");       // 0，不展示
            pointsApi.use(memberId, 30, "ORD-P-1");        // -30
            pointsApi.returnUsed(memberId, 30, "ORD-P-1"); // +30
            pointsApi.revokeEarned(memberId, 40, "RF-P-1"); // -40
        }));

        List<Integer> changes = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            var request = get(mall(shopA, "/me/points-ledger")).param("pageSize", "2").header("Authorization", session.bearer());
            if (cursor != null) {
                request.param("cursor", cursor);
            }
            JsonNode data = data(mvc.perform(request).andExpect(jsonPath("$.code").value(0)).andReturn());
            data.get("list").forEach(item -> changes.add(item.get("changePoints").asInt()));
            cursor = data.get("hasMore").asBoolean() ? data.get("nextCursor").asString() : null;
            pages++;
        } while (cursor != null && pages < 10);

        assertThat(changes).containsExactly(-40, 30, -30, 100);
        assertThat(pages).isEqualTo(2);

        mvc.perform(get(mall(shopA, "/me/points-ledger")).header("Authorization", session.bearer()))
                .andExpect(jsonPath("$.data.list[0].bizType").value("EARN_REVOKE"))
                .andExpect(jsonPath("$.data.list[0].balanceAfter").value(60))
                .andExpect(jsonPath("$.data.list[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$.data.list[0].bizNo").doesNotExist());
        mvc.perform(get(mall(shopA, "/me/points-ledger")).param("cursor", "%%%").header("Authorization", session.bearer()))
                .andExpect(jsonPath("$.code").value(100006));
    }

    @Test
    void requiresACustomerTokenAndAnOpenShop() throws Exception {
        mvc.perform(get(mall(shopA, "/me/member"))).andExpect(status().isUnauthorized());
        // 别的端的 token 在 C 端无效
        mvc.perform(get(mall(shopA, "/me/member")).header("Authorization", merchantToken(A)))
                .andExpect(status().isUnauthorized());

        Session session = login(shopA, newPhone());
        mvc.perform(get(mall("no-such-shop", "/me/member")).header("Authorization", session.bearer()))
                .andExpect(jsonPath("$.code").value(113001));
        createShop(B, "SUSPENDED");
        mvc.perform(get(mall(shopB, "/me/points-ledger")).header("Authorization", session.bearer()))
                .andExpect(jsonPath("$.code").value(111001));
    }
}
