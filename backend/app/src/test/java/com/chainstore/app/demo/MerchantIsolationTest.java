package com.chainstore.app.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.app.demo.enums.DemoNoteStatus;
import com.chainstore.app.demo.mapper.DemoNoteMapper;
import com.chainstore.app.demo.model.DemoNote;
import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 商户隔离（PRD R2）：商户 A 读不到、改不了、删不了商户 B 的数据。
 * 分别从 HTTP 接口（token 里的 merchantId）和 Mapper（各种写法的 SQL）两层验证，数据库是真实的 MySQL。
 */
class MerchantIsolationTest extends IntegrationTest {

    private static final long A = 5001L;
    private static final long B = 5002L;

    @Autowired
    DemoNoteMapper mapper;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;

    @BeforeEach
    void cleanUp() {
        jdbc.sql("DELETE FROM sys_demo_note WHERE merchant_id IN (?, ?)").params(A, B).update();
    }

    private long create(long merchantId, String title) throws Exception {
        MvcResult result = mvc.perform(post("/api/merchant/v1/demo-notes")
                        .header("Authorization", merchantToken(merchantId))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\",\"priceAmount\":100}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        JsonNode data = json.readTree(result.getResponse().getContentAsString()).get("data");
        return Long.parseLong(data.get("id").asString());
    }

    private long merchantIdInDb(long id) {
        return jdbc.sql("SELECT merchant_id FROM sys_demo_note WHERE id = ?").param(id).query(Long.class).single();
    }

    // ---------- HTTP 层 ----------

    @Test
    void merchantACannotSeeMerchantBsDataInListDetailOrFeed() throws Exception {
        long aNote = create(A, "A 的记录");
        long bNote = create(B, "B 的记录");

        // 写入时 merchant_id 来自 token
        assertThat(merchantIdInDb(aNote)).isEqualTo(A);
        assertThat(merchantIdInDb(bNote)).isEqualTo(B);

        // A 的列表只有 A 的数据，total 也只统计 A 的
        mvc.perform(get("/api/merchant/v1/demo-notes").header("Authorization", merchantToken(A)))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list.length()").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(aNote)))
                .andExpect(jsonPath("$.data.list[0].title").value("A 的记录"));
        mvc.perform(get("/api/merchant/v1/demo-notes/feed").header("Authorization", merchantToken(A)))
                .andExpect(jsonPath("$.data.list.length()").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(aNote)));

        // A 按 ID 直接访问 B 的记录：和"不存在"一样
        mvc.perform(get("/api/merchant/v1/demo-notes/" + bNote).header("Authorization", merchantToken(A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(103901))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
        // B 自己能看到
        mvc.perform(get("/api/merchant/v1/demo-notes/" + bNote).header("Authorization", merchantToken(B)))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.title").value("B 的记录"));
    }

    @Test
    void merchantACannotDeleteMerchantBsData() throws Exception {
        long bNote = create(B, "B 的记录");

        mvc.perform(delete("/api/merchant/v1/demo-notes/" + bNote).header("Authorization", merchantToken(A)))
                .andExpect(jsonPath("$.code").value(103901));

        assertThat(jdbc.sql("SELECT deleted FROM sys_demo_note WHERE id = ?").param(bNote).query(Boolean.class).single())
                .isFalse();
    }

    @Test
    void merchantIdSuppliedByTheClientIsIgnored() throws Exception {
        long bNote = create(B, "B 的记录");

        // A 在查询参数、请求头、请求体里冒充 B，都不起作用
        mvc.perform(get("/api/merchant/v1/demo-notes?merchantId=" + B)
                        .header("Authorization", merchantToken(A))
                        .header("X-Merchant-Id", Long.toString(B)))
                .andExpect(jsonPath("$.data.total").value(0));
        MvcResult created = mvc.perform(post("/api/merchant/v1/demo-notes")
                        .header("Authorization", merchantToken(A))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"冒充\",\"priceAmount\":100,\"merchantId\":\"" + B + "\"}"))
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        long id = Long.parseLong(json.readTree(created.getResponse().getContentAsString()).get("data").get("id").asString());

        assertThat(merchantIdInDb(id)).isEqualTo(A);
        mvc.perform(get("/api/merchant/v1/demo-notes").header("Authorization", merchantToken(B)))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(bNote)));
    }

    @Test
    void uniqueTitleIsScopedPerMerchant() throws Exception {
        create(A, "同名");
        create(B, "同名"); // 不同商户可以同名

        mvc.perform(post("/api/merchant/v1/demo-notes")
                        .header("Authorization", merchantToken(A))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"同名\",\"priceAmount\":100}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(102901))
                .andExpect(jsonPath("$.msg").value("标题「同名」已存在"));
    }

    // ---------- Mapper 层：各种写法的 SQL 都被过滤 ----------

    private DemoNote insertAs(long merchantId, String title) {
        return MerchantContext.callAs(merchantId, () -> {
            DemoNote note = new DemoNote();
            note.setTitle(title);
            note.setStatus(DemoNoteStatus.DRAFT);
            note.setPriceAmount(1L);
            mapper.insert(note);
            return note;
        });
    }

    @Test
    void everyQueryStyleIsFilteredByMerchant() {
        DemoNote a = insertAs(A, "a");
        DemoNote b = insertAs(B, "b");

        MerchantContext.runAs(A, () -> {
            assertThat(mapper.selectById(b.getId())).isNull();
            assertThat(mapper.selectById(a.getId())).isNotNull();
            assertThat(mapper.selectList(null)).extracting(DemoNote::getId).containsExactly(a.getId());
            assertThat(mapper.selectCount(null)).isEqualTo(1);
            assertThat(mapper.selectByIds(List.of(a.getId(), b.getId()))).extracting(DemoNote::getId).containsExactly(a.getId());
            // 分页及其 count
            Page<DemoNote> page = mapper.selectPage(Page.of(1, 10), null);
            assertThat(page.getTotal()).isEqualTo(1);
            assertThat(page.getRecords()).extracting(DemoNote::getId).containsExactly(a.getId());
            // 手写 SQL
            assertThat(mapper.countAll()).isEqualTo(1);
            // 条件里带 OR 也逃不出商户范围
            assertThat(mapper.idsWithAlwaysTrueOr("x")).containsExactly(a.getId());
            // 条件构造器里显式写别的商户，也只会得到空结果
            assertThat(mapper.selectList(Wrappers.<DemoNote>lambdaQuery().eq(DemoNote::getMerchantId, B))).isEmpty();
        });
    }

    @Test
    void updatesAndDeletesFromAnotherMerchantAffectNothing() {
        DemoNote b = insertAs(B, "b");

        MerchantContext.runAs(A, () -> {
            DemoNote forged = new DemoNote();
            forged.setId(b.getId());
            forged.setTitle("被 A 改了");
            assertThat(mapper.updateById(forged)).isZero();
            assertThat(mapper.renameById(b.getId(), "被 A 改了")).isZero();
            assertThat(mapper.deleteById(b.getId())).isZero();
            assertThat(mapper.delete(Wrappers.<DemoNote>lambdaQuery().eq(DemoNote::getTitle, "b"))).isZero();
        });

        assertThat(jdbc.sql("SELECT title FROM sys_demo_note WHERE id = ? AND deleted = 0").param(b.getId())
                .query(String.class).single()).isEqualTo("b");
        // B 自己可以改
        MerchantContext.runAs(B, () -> assertThat(mapper.renameById(b.getId(), "b2")).isEqualTo(1));
    }

    @Test
    void insertAlwaysUsesTheContextMerchantEvenIfTheEntityClaimsAnother() {
        DemoNote forged = MerchantContext.callAs(A, () -> {
            DemoNote note = new DemoNote();
            note.setMerchantId(B); // 代码里误传了别的商户（或复制了别的实体）
            note.setTitle("forged");
            note.setStatus(DemoNoteStatus.DRAFT);
            note.setPriceAmount(1L);
            mapper.insert(note);
            return note;
        });

        assertThat(merchantIdInDb(forged.getId())).as("实体上的 merchantId 不参与写入").isEqualTo(A);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_demo_note WHERE merchant_id = ?").param(B).query(Long.class).single())
                .isZero();
    }

    @Test
    void aRowCannotBeMovedToAnotherMerchant() {
        DemoNote a = insertAs(A, "a");

        MerchantContext.runAs(A, () -> {
            DemoNote update = new DemoNote();
            update.setId(a.getId());
            update.setMerchantId(B);
            update.setTitle("a2");
            assertThat(mapper.updateById(update)).isEqualTo(1);
            // 手写 SQL 改 merchant_id：直接拒绝
            assertThatThrownBy(() -> mapper.moveToMerchant(a.getId(), B)).hasRootCauseInstanceOf(IllegalStateException.class);
        });

        assertThat(merchantIdInDb(a.getId())).isEqualTo(A);
        assertThat(MerchantContext.callAs(A, () -> mapper.selectById(a.getId())).getMerchantId()).isEqualTo(A);
    }

    @Test
    void accessWithoutMerchantContextFailsInsteadOfReturningEverything() {
        insertAs(A, "a");

        assertThat(MerchantContext.get()).isNull();
        assertThatThrownBy(() -> mapper.selectList(null)).hasRootCauseInstanceOf(MissingMerchantContextException.class);
        assertThatThrownBy(() -> mapper.countAll()).hasRootCauseInstanceOf(MissingMerchantContextException.class);
        assertThatThrownBy(() -> mapper.renameById(1L, "x")).hasRootCauseInstanceOf(MissingMerchantContextException.class);
    }

    @Test
    void platformTokenCannotReachMerchantEndpoints() throws Exception {
        create(A, "a");

        mvc.perform(get("/api/merchant/v1/demo-notes").header("Authorization", platformToken()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(101001));
        mvc.perform(get("/api/merchant/v1/demo-notes")).andExpect(status().isUnauthorized());
    }
}
