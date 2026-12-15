package com.chainstore.app.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.member.api.MemberApi;
import com.chainstore.member.api.PointsApi;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 商户后台的会员列表、详情、积分流水、手动调整：角色权限、审计日志与商户隔离（F8）。 */
class MemberAdminApiTest extends IntegrationTest {

    private static final long A = 8201L;
    private static final long B = 8202L;
    private static final String BASE = "/api/merchant/v1/members";

    // 顾客是平台级账号：两个商户共用
    private static final long LIN = 82_000_001L;
    private static final long ZHOU = 82_000_002L;
    private static final long SU = 82_000_003L;

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    MemberApi memberApi;
    @Autowired
    PointsApi pointsApi;
    @Autowired
    TransactionTemplate tx;

    long linInA;
    long zhouInA;
    long suInA;
    long linInB;

    @BeforeEach
    void seed() {
        ensureMerchant(A);
        ensureMerchant(B);
        jdbc.sql("DELETE FROM mbr_points_ledger WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM mbr_member WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM sys_audit_log WHERE merchant_id IN (?, ?)").params(A, B).update();
        customer(LIN, "13800008821", "林知夏");
        customer(ZHOU, "13900002010", "周明远");
        customer(SU, "13700008821", "苏晴");

        linInA = join(A, LIN, "2026-08-12 10:00:00");
        zhouInA = join(A, ZHOU, "2026-10-03 10:00:00");
        suInA = join(A, SU, "2026-11-19 10:00:00");
        linInB = join(B, LIN, "2026-12-01 10:00:00");
        MerchantContext.runAs(A, () -> tx.executeWithoutResult(s -> {
            pointsApi.earn(linInA, 128_000, "PAY-A-1");
            pointsApi.use(linInA, 100, "ORD-A-1");
        }));
    }

    private void customer(long id, String phone, String nickname) {
        jdbc.sql("""
                INSERT INTO auth_customer (id, phone, nickname, status, created_at, updated_at)
                VALUES (?, ?, ?, 'ACTIVE', NOW(3), NOW(3))
                ON DUPLICATE KEY UPDATE nickname = VALUES(nickname)
                """).params(id, phone, nickname).update();
    }

    private long join(long merchantId, long customerId, String joinedAt) {
        long memberId = MerchantContext.callAs(merchantId, () -> tx.execute(s -> memberApi.ensureMember(customerId)));
        jdbc.sql("UPDATE mbr_member SET joined_at = ? WHERE id = ?").params(joinedAt, memberId).update();
        return memberId;
    }

    private String role(long merchantId, String role) {
        // 员工 token 要对应真实的员工记录（F2 每个请求都会校验员工存在且启用）
        return merchantToken(merchantId, role);
    }

    private ResultActions adjust(String token, long memberId, String body) throws Exception {
        return mvc.perform(post(BASE + "/" + memberId + "/points-adjust").header("Authorization", token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private int balance(long memberId) {
        return jdbc.sql("SELECT points_balance FROM mbr_member WHERE id = ?").param(memberId).query(Integer.class).single();
    }

    // ---------- 查询 ----------

    @Test
    void listShowsMaskedPhoneNicknameAndTotalsNewestFirst() throws Exception {
        mvc.perform(get(BASE).header("Authorization", merchantToken(A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(suInA)))
                .andExpect(jsonPath("$.data.list[2].id").value(Long.toString(linInA)))
                .andExpect(jsonPath("$.data.list[2].customerId").value(Long.toString(LIN)))
                .andExpect(jsonPath("$.data.list[2].nickname").value("林知夏"))
                .andExpect(jsonPath("$.data.list[2].phone").value("138****8821"))
                .andExpect(jsonPath("$.data.list[2].pointsBalance").value(1180))
                .andExpect(jsonPath("$.data.list[2].totalPaidAmount").value(128_000))
                .andExpect(jsonPath("$.data.list[2].orderCount").value(1))
                .andExpect(jsonPath("$.data.list[2].joinedAt").value("2026-08-12T10:00:00+08:00"))
                .andExpect(jsonPath("$.data.list[1].lastOrderAt").value(nullValue()));
    }

    @Test
    void listFiltersByPhoneSuffixFullPhoneAndJoinDate() throws Exception {
        String token = merchantToken(A);
        mvc.perform(get(BASE).param("phone", "8821").header("Authorization", token))
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.list[*].id").value(containsInAnyOrder(Long.toString(linInA), Long.toString(suInA))));
        mvc.perform(get(BASE).param("phone", "13900002010").header("Authorization", token))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(zhouInA)));
        mvc.perform(get(BASE).param("phone", "13999999999").header("Authorization", token))
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.list.length()").value(0));
        mvc.perform(get(BASE).param("joinedFrom", "2026-10-03").param("joinedTo", "2026-11-19").header("Authorization", token))
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.list[*].id").value(containsInAnyOrder(Long.toString(zhouInA), Long.toString(suInA))));
        mvc.perform(get(BASE).param("phone", "882").header("Authorization", token))
                .andExpect(jsonPath("$.code").value(190004));
        mvc.perform(get(BASE).param("sort", "pointsBalance,desc").header("Authorization", token))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(linInA)));
        mvc.perform(get(BASE).param("sort", "customer_id,desc").header("Authorization", token))
                .andExpect(jsonPath("$.code").value(100005));

        // phone_last4 已在入会时冗余写入本表
        assertThat(jdbc.sql("SELECT phone_last4 FROM mbr_member WHERE id = ?").param(linInA).query(String.class).single())
                .isEqualTo("8821");
        assertThat(jdbc.sql("SELECT phone_last4 FROM mbr_member WHERE id = ?").param(zhouInA).query(String.class).single())
                .isEqualTo("2010");
        assertThat(jdbc.sql("SELECT phone_last4 FROM mbr_member WHERE id = ?").param(suInA).query(String.class).single())
                .isEqualTo("8821");
    }

    @Test
    void phoneSuffixFilterQueriesMemberTableDirectlyWithMerchantIsolation() throws Exception {
        // 构造一个只存在于 mbr_member.phone_last4 的后缀值（不依赖 auth_customer 后缀扫描），验证直接查本表
        jdbc.sql("UPDATE mbr_member SET phone_last4 = '7799' WHERE id = ?").param(suInA).update();
        // 商户 B 也放一条相同 phone_last4，验证按后四位筛选严格按商户隔离
        jdbc.sql("UPDATE mbr_member SET phone_last4 = '7799' WHERE id = ?").param(linInB).update();

        mvc.perform(get(BASE).param("phone", "7799").header("Authorization", merchantToken(A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(suInA)));

        mvc.perform(get(BASE).param("phone", "7799").header("Authorization", merchantToken(B)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(linInB)));

        // 商户 B 查商户 A 独有的后四位：查不到
        mvc.perform(get(BASE).param("phone", "2010").header("Authorization", merchantToken(B)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.list.length()").value(0));
    }

    @Test
    @Transactional
    void phoneSuffixFilterCanPagePastOneThousandMatchingCustomers() throws Exception {
        jdbc.sql("""
                INSERT INTO auth_customer (id, phone, nickname, status, created_at, updated_at)
                WITH RECURSIVE numbers(seq) AS (
                    SELECT 0 UNION ALL SELECT seq + 1 FROM numbers WHERE seq < 999
                )
                SELECT 82010000 + seq, CONCAT('188', LPAD(seq, 4, '0'), '0012'), CONCAT('会员', seq),
                       'ACTIVE', NOW(3), NOW(3) FROM numbers
                """).update();
        jdbc.sql("""
                INSERT INTO mbr_member (id, merchant_id, customer_id, phone_last4, joined_at, created_at, updated_at)
                SELECT id, ?, id, RIGHT(phone, 4), NOW(3), NOW(3), NOW(3)
                FROM auth_customer WHERE id BETWEEN 82010000 AND 82010999
                """).param(A).update();
        long lastCustomer = 82_011_000L;
        customer(lastCustomer, "18810000012", "第 1001 位");
        long lastMember = join(A, lastCustomer, "2026-12-01 10:00:00");
        long otherMember = join(B, lastCustomer, "2026-12-01 10:00:00");

        mvc.perform(get(BASE).param("phone", "0012").param("sort", "id,asc")
                        .param("pageSize", "100").param("pageNo", "11").header("Authorization", merchantToken(A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1001))
                .andExpect(jsonPath("$.data.list.length()").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(lastMember)))
                .andExpect(jsonPath("$.data.list[0].phone").value("188****0012"));
        mvc.perform(get(BASE).param("phone", "0012").header("Authorization", merchantToken(B)))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(otherMember)));
    }

    @Test
    void detailAndLedger() throws Exception {
        String token = merchantToken(A);
        mvc.perform(get(BASE + "/" + linInA).header("Authorization", token))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.phone").value("138****8821"))
                .andExpect(jsonPath("$.data.pointsBalance").value(1180));
        mvc.perform(get(BASE + "/" + linInA + "/points-ledger").header("Authorization", token))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.list[0].bizType").value("USE"))
                .andExpect(jsonPath("$.data.list[0].changePoints").value(-100))
                .andExpect(jsonPath("$.data.list[0].balanceAfter").value(1180))
                .andExpect(jsonPath("$.data.list[0].bizNo").value("ORD-A-1"))
                .andExpect(jsonPath("$.data.list[1].bizType").value("EARN"))
                .andExpect(jsonPath("$.data.list[1].changePoints").value(1280));
        mvc.perform(get(BASE + "/" + linInA + "/points-ledger").param("pageSize", "1").param("pageNo", "2")
                        .header("Authorization", token))
                .andExpect(jsonPath("$.data.list.length()").value(1))
                .andExpect(jsonPath("$.data.list[0].bizType").value("EARN"));
    }

    // ---------- 手动调整 ----------

    @Test
    void ownerAdjustmentWritesTheLedgerAndTheAuditLog() throws Exception {
        adjust(role(A, "OWNER"), linInA, "{\"points\":200,\"remark\":\"老客生日月关怀赠送\"}")
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.bizType").value("ADJUST"))
                .andExpect(jsonPath("$.data.changePoints").value(200))
                .andExpect(jsonPath("$.data.balanceAfter").value(1380))
                .andExpect(jsonPath("$.data.remark").value("老客生日月关怀赠送"))
                .andExpect(jsonPath("$.data.operatorId").value(Long.toString(ensureStaff(A, "OWNER"))));
        adjust(role(A, "ADMIN"), linInA, "{\"points\":-380,\"remark\":\"误发扣回\"}")
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.balanceAfter").value(1000));

        assertThat(balance(linInA)).isEqualTo(1000);
        var audits = jdbc.sql("""
                SELECT actor_type, actor_id, action, target_type, target_id, detail FROM sys_audit_log
                WHERE merchant_id = ? AND target_type = 'MEMBER' AND target_id = ? ORDER BY created_at, id
                """).params(A, linInA).query().listOfRows();
        assertThat(audits).hasSize(2);
        Map<String, Object> first = audits.getFirst();
        assertThat(first.get("actor_type")).isEqualTo("STAFF");
        assertThat(first.get("actor_id")).isEqualTo(ensureStaff(A, "OWNER"));
        assertThat(first.get("action")).isEqualTo("POINTS_ADJUST");
        JsonNode detail = json.readTree(first.get("detail").toString());
        assertThat(detail.get("points").asInt()).isEqualTo(200);
        assertThat(detail.get("balanceAfter").asInt()).isEqualTo(1380);
        assertThat(detail.get("remark").asString()).isEqualTo("老客生日月关怀赠送");
    }

    @Test
    void adjustmentValidation() throws Exception {
        String owner = role(A, "OWNER");
        adjust(owner, linInA, "{\"points\":-1181,\"remark\":\"扣成负数\"}").andExpect(jsonPath("$.code").value(192001));
        adjust(owner, linInA, "{\"points\":0,\"remark\":\"零\"}").andExpect(jsonPath("$.code").value(190003));
        adjust(owner, linInA, "{\"points\":10,\"remark\":\"  \"}")
                .andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("remark"));
        adjust(owner, linInA, "{\"points\":1000001,\"remark\":\"太多\"}").andExpect(jsonPath("$.code").value(100001));
        mvc.perform(post(BASE + "/" + linInA + "/points-adjust").header("Authorization", owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"points\":10,\"remark\":\"没有幂等键\"}"))
                .andExpect(jsonPath("$.code").value(100003));
        assertThat(balance(linInA)).isEqualTo(1180);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_audit_log WHERE merchant_id = ? AND target_type = 'MEMBER'").param(A)
                .query(Long.class).single()).isZero();
    }

    @Test
    void theSameIdempotencyKeyAdjustsOnlyOnce() throws Exception {
        String owner = role(A, "OWNER");
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(BASE + "/" + linInA + "/points-adjust").header("Authorization", owner)
                            .header("Idempotency-Key", "adjust-once-" + linInA)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"points\":50,\"remark\":\"补偿\"}"))
                    .andExpect(jsonPath("$.code").value(0))
                    .andExpect(jsonPath("$.data.balanceAfter").value(1230));
        }
        assertThat(balance(linInA)).isEqualTo(1230);
    }

    // ---------- 角色 ----------

    @Test
    void storeManagerCanReadButCannotAdjust() throws Exception {
        String manager = role(A, "STORE_MANAGER");
        mvc.perform(get(BASE).header("Authorization", manager)).andExpect(jsonPath("$.code").value(0));
        mvc.perform(get(BASE + "/" + linInA).header("Authorization", manager)).andExpect(jsonPath("$.code").value(0));
        mvc.perform(get(BASE + "/" + linInA + "/points-ledger").header("Authorization", manager))
                .andExpect(jsonPath("$.code").value(0));

        adjust(manager, linInA, "{\"points\":100,\"remark\":\"店长想加分\"}").andExpect(status().isForbidden());

        assertThat(balance(linInA)).isEqualTo(1180);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE member_id = ? AND biz_type = 'ADJUST'")
                .param(linInA).query(Long.class).single()).isZero();
    }

    @Test
    void clerksAndCustomersCannotAccessMembers() throws Exception {
        mvc.perform(get(BASE).header("Authorization", role(A, "CLERK"))).andExpect(status().isForbidden());
        adjust(role(A, "CLERK"), linInA, "{\"points\":1,\"remark\":\"x\"}").andExpect(status().isForbidden());
        // 顾客 token 在商户后台无效
        mvc.perform(get(BASE).header("Authorization", "Bearer " + tokens.issue(LoginUser.customer(LIN))))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
    }

    // ---------- 商户隔离 ----------

    @Test
    void merchantBCannotSeeOrAdjustMerchantAMembers() throws Exception {
        String ownerB = role(B, "OWNER");

        mvc.perform(get(BASE).header("Authorization", ownerB))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(linInB)))
                .andExpect(jsonPath("$.data.list[0].pointsBalance").value(0));
        mvc.perform(get(BASE).param("phone", "8821").header("Authorization", ownerB))
                .andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get(BASE + "/" + linInA).header("Authorization", ownerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(193001))
                .andExpect(jsonPath("$.data").value(nullValue()));
        mvc.perform(get(BASE + "/" + linInA + "/points-ledger").header("Authorization", ownerB))
                .andExpect(jsonPath("$.code").value(193001));
        adjust(ownerB, linInA, "{\"points\":-1000,\"remark\":\"跨商户扣分\"}").andExpect(jsonPath("$.code").value(193001));

        assertThat(balance(linInA)).isEqualTo(1180);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM mbr_points_ledger WHERE member_id = ?").param(linInA)
                .query(Long.class).single()).isEqualTo(2);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_audit_log WHERE target_type = 'MEMBER' AND target_id = ?").param(linInA)
                .query(Long.class).single()).isZero();
    }
}
