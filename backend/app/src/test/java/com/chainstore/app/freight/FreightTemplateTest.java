package com.chainstore.app.freight;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.error.BizException;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.common.tenant.MissingMerchantContextException;
import com.chainstore.fulfillment.api.FreightApi;
import com.chainstore.fulfillment.api.FreightApi.FreightGroupQuote;
import com.chainstore.fulfillment.api.FreightApi.FreightLine;
import com.chainstore.fulfillment.api.FreightApi.FreightQuote;
import com.chainstore.fulfillment.api.FreightApi.FreightRequest;
import com.chainstore.fulfillment.api.FreightTemplateUsageChecker;
import com.chainstore.fulfillment.api.FulfillmentErrorCode;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/** 运费模板管理、试算、FreightApi 计算，以及商户隔离（F7）。 */
@Import(FreightTemplateTest.Config.class)
class FreightTemplateTest extends IntegrationTest {

    private static final long A = 7101L;
    private static final long B = 7102L;
    private static final String BASE = "/api/merchant/v1/freight-templates";

    /** 可以在测试里设定"被引用次数"的扩展点实现，代替商品模块（F5）。 */
    static final class StubUsageChecker implements FreightTemplateUsageChecker {

        final Map<Long, Long> usages = new ConcurrentHashMap<>();

        @Override
        public long countUsages(long templateId) {
            return usages.getOrDefault(templateId, 0L);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        StubUsageChecker stubUsageChecker() {
            return new StubUsageChecker();
        }
    }

    @Autowired
    JdbcClient jdbc;
    @Autowired
    JsonMapper json;
    @Autowired
    FreightApi freightApi;
    @Autowired
    StubUsageChecker usageChecker;

    @BeforeEach
    void cleanUp() {
        jdbc.sql("DELETE FROM ful_freight_rule WHERE merchant_id IN (?, ?)").params(A, B).update();
        jdbc.sql("DELETE FROM ful_freight_template WHERE merchant_id IN (?, ?)").params(A, B).update();
        usageChecker.usages.clear();
    }

    /** 按件：默认首 1 件 10 元续 1 件 5 元；新疆、西藏首 1 件 20 元续 1 件 10 元；港澳台不在 sys_region 里，用海南做不配送。满 99 元包邮。 */
    static final String PIECE_TEMPLATE = """
            {"name":"全国包邮（默认）","chargeType":"BY_PIECE","freeThresholdAmount":9900,"rules":[
              {"regionCodes":["460000"],"isDefault":false,"deliverable":false},
              {"regionCodes":["650000","540000"],"isDefault":false,"firstUnit":1,"firstFeeAmount":2000,"additionalUnit":1,"additionalFeeAmount":1000,"deliverable":true},
              {"regionCodes":[],"isDefault":true,"firstUnit":1,"firstFeeAmount":1000,"additionalUnit":1,"additionalFeeAmount":500,"deliverable":true}
            ]}""";

    /** 按重量：首重 1000 克 12 元，续重 500 克 3 元；不包邮。 */
    static final String WEIGHT_TEMPLATE = """
            {"name":"冷链生鲜 · 按重量","chargeType":"BY_WEIGHT","freeThresholdAmount":0,"rules":[
              {"regionCodes":[],"isDefault":true,"firstUnit":1000,"firstFeeAmount":1200,"additionalUnit":500,"additionalFeeAmount":300,"deliverable":true}
            ]}""";

    private String owner(long merchantId) {
        return merchantToken(merchantId);
    }

    private String withRole(long merchantId, String role) {
        return "Bearer " + tokens.issue(LoginUser.merchant(merchantId * 10 + 1, merchantId, role));
    }

    private ResultActions postJson(String url, String token, String body) throws Exception {
        return mvc.perform(post(url).header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions putJson(String url, String token, String body) throws Exception {
        return mvc.perform(put(url).header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long create(long merchantId, String body) throws Exception {
        MvcResult result = postJson(BASE, owner(merchantId), body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return Long.parseLong(json.readTree(result.getResponse().getContentAsString()).get("data").get("id").asString());
    }

    private long liveRuleCount(long templateId) {
        return jdbc.sql("SELECT COUNT(*) FROM ful_freight_rule WHERE template_id = ? AND deleted = 0").param(templateId)
                .query(Long.class).single();
    }

    // ---------- 管理 ----------

    @Test
    void createStoresTheTemplateAndReturnsRulesInDisplayOrder() throws Exception {
        long id = create(A, PIECE_TEMPLATE);

        mvc.perform(get(BASE + "/" + id).header("Authorization", owner(A)))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(Long.toString(id)))
                .andExpect(jsonPath("$.data.name").value("全国包邮（默认）"))
                .andExpect(jsonPath("$.data.chargeType").value("BY_PIECE"))
                .andExpect(jsonPath("$.data.freeThresholdAmount").value(9900))
                .andExpect(jsonPath("$.data.rules.length()").value(3))
                // 默认规则在最前，地区为空
                .andExpect(jsonPath("$.data.rules[0].isDefault").value(true))
                .andExpect(jsonPath("$.data.rules[0].regionCodes.length()").value(0))
                .andExpect(jsonPath("$.data.rules[0].firstUnit").value(1))
                .andExpect(jsonPath("$.data.rules[0].firstFeeAmount").value(1000))
                .andExpect(jsonPath("$.data.rules[0].additionalUnit").value(1))
                .andExpect(jsonPath("$.data.rules[0].additionalFeeAmount").value(500))
                // 指定地区：编码排好序，带省名
                .andExpect(jsonPath("$.data.rules[1].regionCodes", contains("540000", "650000")))
                .andExpect(jsonPath("$.data.rules[1].regionNames", contains("西藏自治区", "新疆维吾尔自治区")))
                .andExpect(jsonPath("$.data.rules[1].firstFeeAmount").value(2000))
                .andExpect(jsonPath("$.data.rules[1].deliverable").value(true))
                // 不配送地区在最后，单位和费用为 0
                .andExpect(jsonPath("$.data.rules[2].regionCodes", contains("460000")))
                .andExpect(jsonPath("$.data.rules[2].deliverable").value(false))
                .andExpect(jsonPath("$.data.rules[2].firstUnit").value(0))
                .andExpect(jsonPath("$.data.rules[2].firstFeeAmount").value(0));

        assertThat(jdbc.sql("SELECT merchant_id FROM ful_freight_template WHERE id = ?").param(id).query(Long.class).single())
                .isEqualTo(A);
        assertThat(jdbc.sql("SELECT DISTINCT merchant_id FROM ful_freight_rule WHERE template_id = ?").param(id)
                .query(Long.class).list()).containsExactly(A);
    }

    @Test
    void listReturnsSummariesNewestFirst() throws Exception {
        long piece = create(A, PIECE_TEMPLATE);
        long weight = create(A, WEIGHT_TEMPLATE);

        mvc.perform(get(BASE).header("Authorization", owner(A)))
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(weight)))
                .andExpect(jsonPath("$.data.list[0].chargeType").value("BY_WEIGHT"))
                .andExpect(jsonPath("$.data.list[0].regionRuleCount").value(0))
                .andExpect(jsonPath("$.data.list[0].undeliverableProvinceCount").value(0))
                .andExpect(jsonPath("$.data.list[1].id").value(Long.toString(piece)))
                .andExpect(jsonPath("$.data.list[1].freeThresholdAmount").value(9900))
                .andExpect(jsonPath("$.data.list[1].regionRuleCount").value(1))
                .andExpect(jsonPath("$.data.list[1].undeliverableProvinceCount").value(1));

        mvc.perform(get(BASE + "?sort=name,asc").header("Authorization", owner(A)))
                .andExpect(jsonPath("$.code").value(100005));
    }

    @Test
    void updateReplacesFieldsAndAllRules() throws Exception {
        long id = create(A, PIECE_TEMPLATE);

        putJson(BASE + "/" + id, owner(A), WEIGHT_TEMPLATE.replace("冷链生鲜 · 按重量", "改成按重量"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.name").value("改成按重量"))
                .andExpect(jsonPath("$.data.chargeType").value("BY_WEIGHT"))
                .andExpect(jsonPath("$.data.freeThresholdAmount").value(0))
                .andExpect(jsonPath("$.data.rules.length()").value(1))
                .andExpect(jsonPath("$.data.rules[0].firstUnit").value(1000));

        assertThat(liveRuleCount(id)).isEqualTo(1);
    }

    @Test
    void invalidRulesAreRejectedWithSpecificErrors() throws Exception {
        String head = "{\"name\":\"x\",\"chargeType\":\"BY_PIECE\",\"freeThresholdAmount\":0,\"rules\":[";
        String def = "{\"regionCodes\":[],\"isDefault\":true,\"firstUnit\":1,\"firstFeeAmount\":100,\"additionalUnit\":1,\"additionalFeeAmount\":100,\"deliverable\":true}";
        String region = "{\"regionCodes\":[%s],\"isDefault\":false,\"firstUnit\":1,\"firstFeeAmount\":100,\"additionalUnit\":1,\"additionalFeeAmount\":100,\"deliverable\":true}";

        // 没有默认规则 / 两条默认规则
        postJson(BASE, owner(A), head + region.formatted("\"330000\"") + "]}").andExpect(jsonPath("$.code").value(170001));
        postJson(BASE, owner(A), head + def + "," + def + "]}").andExpect(jsonPath("$.code").value(170001));
        // 市级编码、不存在的编码
        postJson(BASE, owner(A), head + def + "," + region.formatted("\"330100\"") + "]}")
                .andExpect(jsonPath("$.code").value(170002))
                .andExpect(jsonPath("$.msg").value("地区编码 330100 不是有效的省份"));
        postJson(BASE, owner(A), head + def + "," + region.formatted("\"999999\"") + "]}").andExpect(jsonPath("$.code").value(170002));
        // 同一省出现在两条规则里
        postJson(BASE, owner(A), head + def + "," + region.formatted("\"330000\"") + "," + region.formatted("\"330000\",\"320000\"") + "]}")
                .andExpect(jsonPath("$.code").value(170003))
                .andExpect(jsonPath("$.msg").value("浙江省 在多条运费规则中重复设置"));
        // 指定地区规则没有选省
        postJson(BASE, owner(A), head + def + "," + region.formatted("") + "]}").andExpect(jsonPath("$.code").value(170004));
        // 可配送规则的首件为 0、缺续件
        postJson(BASE, owner(A), head + def.replace("\"firstUnit\":1", "\"firstUnit\":0") + "]}").andExpect(jsonPath("$.code").value(170005));
        postJson(BASE, owner(A), head + def.replace("\"additionalUnit\":1,", "") + "]}").andExpect(jsonPath("$.code").value(170005));
        // Bean Validation：名称为空、运费为负数
        postJson(BASE, owner(A), head.replace("\"name\":\"x\"", "\"name\":\" \"") + def + "]}")
                .andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("name"));
        postJson(BASE, owner(A), head + def.replace("\"firstFeeAmount\":100", "\"firstFeeAmount\":-1") + "]}")
                .andExpect(jsonPath("$.code").value(100001));

        assertThat(jdbc.sql("SELECT COUNT(*) FROM ful_freight_template WHERE merchant_id = ?").param(A).query(Long.class).single())
                .isZero();
    }

    @Test
    void deleteRemovesTheTemplateAndItsRules() throws Exception {
        long id = create(A, PIECE_TEMPLATE);

        mvc.perform(delete(BASE + "/" + id).header("Authorization", owner(A))).andExpect(jsonPath("$.code").value(0));

        mvc.perform(get(BASE + "/" + id).header("Authorization", owner(A))).andExpect(jsonPath("$.code").value(173001));
        mvc.perform(delete(BASE + "/" + id).header("Authorization", owner(A))).andExpect(jsonPath("$.code").value(173001));
        assertThat(liveRuleCount(id)).isZero();
    }

    @Test
    void templateInUseCannotBeDeleted() throws Exception {
        long id = create(A, PIECE_TEMPLATE);
        usageChecker.usages.put(id, 3L);

        mvc.perform(delete(BASE + "/" + id).header("Authorization", owner(A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(172001))
                .andExpect(jsonPath("$.msg").value("该运费模板正在被 3 个商品使用，不能删除"));
        mvc.perform(get(BASE + "/" + id).header("Authorization", owner(A))).andExpect(jsonPath("$.code").value(0));
        assertThat(liveRuleCount(id)).isEqualTo(3);
    }

    @Test
    void onlyOwnerAndAdminCanManageTemplates() throws Exception {
        create(A, PIECE_TEMPLATE);

        mvc.perform(get(BASE).header("Authorization", withRole(A, "ADMIN"))).andExpect(jsonPath("$.data.total").value(1));
        for (String role : List.of("STORE_MANAGER", "CLERK")) {
            mvc.perform(get(BASE).header("Authorization", withRole(A, role)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(101002));
            postJson(BASE, withRole(A, role), WEIGHT_TEMPLATE).andExpect(status().isForbidden());
        }
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE).header("Authorization", platformToken())).andExpect(status().isUnauthorized());
    }

    // ---------- 试算 ----------

    @Test
    void previewWithASavedTemplate() throws Exception {
        long id = create(A, PIECE_TEMPLATE);
        String body = "{\"templateId\":\"%d\",\"provinceCode\":\"%s\",\"quantity\":3,\"goodsAmount\":%d}";

        postJson(BASE + "/preview", owner(A), body.formatted(id, "330000", 5000))
                .andExpect(jsonPath("$.data.deliverable").value(true))
                .andExpect(jsonPath("$.data.freeShipping").value(false))
                .andExpect(jsonPath("$.data.freightAmount").value(2000))
                .andExpect(jsonPath("$.data.matchedRule").value("DEFAULT"))
                .andExpect(jsonPath("$.data.provinceName").value("浙江省"));
        postJson(BASE + "/preview", owner(A), body.formatted(id, "650000", 5000))
                .andExpect(jsonPath("$.data.freightAmount").value(4000))
                .andExpect(jsonPath("$.data.matchedRule").value("REGION"));
        postJson(BASE + "/preview", owner(A), body.formatted(id, "330000", 9900))
                .andExpect(jsonPath("$.data.freeShipping").value(true))
                .andExpect(jsonPath("$.data.freightAmount").value(0));
        postJson(BASE + "/preview", owner(A), body.formatted(id, "460000", 9900))
                .andExpect(jsonPath("$.data.deliverable").value(false))
                .andExpect(jsonPath("$.data.freightAmount").value(0))
                .andExpect(jsonPath("$.data.matchedRule").value(nullValue()));
    }

    @Test
    void previewWithAnUnsavedDraft() throws Exception {
        postJson(BASE + "/preview", owner(A),
                "{\"template\":" + WEIGHT_TEMPLATE + ",\"provinceCode\":\"110000\",\"quantity\":1,\"weightGrams\":1501}")
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.freightAmount").value(1800));

        assertThat(jdbc.sql("SELECT COUNT(*) FROM ful_freight_template WHERE merchant_id = ?").param(A).query(Long.class).single())
                .as("试算不保存").isZero();
    }

    @Test
    void previewRequiresExactlyOneTemplateSourceAndAValidProvince() throws Exception {
        long id = create(A, WEIGHT_TEMPLATE);

        postJson(BASE + "/preview", owner(A), "{\"provinceCode\":\"110000\",\"quantity\":1}")
                .andExpect(jsonPath("$.code").value(170007));
        postJson(BASE + "/preview", owner(A), "{\"templateId\":\"" + id + "\",\"template\":" + WEIGHT_TEMPLATE
                + ",\"provinceCode\":\"110000\",\"quantity\":1}")
                .andExpect(jsonPath("$.code").value(170007));
        postJson(BASE + "/preview", owner(A), "{\"templateId\":\"" + id + "\",\"provinceCode\":\"110100\",\"quantity\":1}")
                .andExpect(jsonPath("$.code").value(170006));
        postJson(BASE + "/preview", owner(A), "{\"templateId\":\"" + id + "\",\"provinceCode\":\"110000\",\"quantity\":0}")
                .andExpect(jsonPath("$.code").value(100001));
    }

    // ---------- FreightApi ----------

    @Test
    void calculateSumsTwoTemplatesInOneOrder() throws Exception {
        long piece = create(A, PIECE_TEMPLATE);
        long weight = create(A, WEIGHT_TEMPLATE);

        // 按件：2 + 1 = 3 件、50 元，不满 99 → 10 + 5×2 = 20.00；按重量：2 × 800 克 = 1600 克 → 12 + 3×2 = 18.00
        FreightQuote quote = MerchantContext.callAs(A, () -> freightApi.calculate(new FreightRequest("330000", List.of(
                new FreightLine(piece, 2, 0, 3000), new FreightLine(weight, 2, 800, 6000), new FreightLine(piece, 1, 0, 2000)))));

        assertThat(quote.freightAmount()).isEqualTo(3800);
        assertThat(quote.deliverable()).isTrue();
        assertThat(quote.undeliverableLineIndexes()).isEmpty();
        assertThat(quote.groups()).containsExactly(
                new FreightGroupQuote(piece, List.of(0, 2), true, false, 2000),
                new FreightGroupQuote(weight, List.of(1), true, false, 1800));
    }

    @Test
    void calculateReportsUndeliverableLines() throws Exception {
        long piece = create(A, PIECE_TEMPLATE);
        long weight = create(A, WEIGHT_TEMPLATE);

        FreightQuote quote = MerchantContext.callAs(A, () -> freightApi.calculate(new FreightRequest("460000", List.of(
                new FreightLine(weight, 1, 500, 100), new FreightLine(piece, 1, 0, 100)))));

        assertThat(quote.deliverable()).isFalse();
        assertThat(quote.undeliverableLineIndexes()).containsExactly(1);
        assertThat(quote.freightAmount()).isEqualTo(1200);
    }

    @Test
    void calculateRejectsAnInvalidProvince() throws Exception {
        long piece = create(A, PIECE_TEMPLATE);

        assertThatThrownBy(() -> MerchantContext.callAs(A, () -> freightApi.calculate(
                new FreightRequest("330100", List.of(new FreightLine(piece, 1, 0, 0))))))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(FulfillmentErrorCode.DELIVERY_REGION_INVALID));
    }

    // ---------- 商户隔离 ----------

    @Test
    void merchantACannotSeeOrUseMerchantBsTemplates() throws Exception {
        long aTemplate = create(A, WEIGHT_TEMPLATE);
        long bTemplate = create(B, PIECE_TEMPLATE);

        mvc.perform(get(BASE).header("Authorization", owner(A)))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(aTemplate)));
        mvc.perform(get(BASE + "/" + bTemplate).header("Authorization", owner(A)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(173001))
                .andExpect(jsonPath("$.data").value(nullValue()));
        postJson(BASE + "/preview", owner(A), "{\"templateId\":\"" + bTemplate + "\",\"provinceCode\":\"330000\",\"quantity\":1}")
                .andExpect(jsonPath("$.code").value(173001));

        // FreightApi：在 A 的上下文里用 B 的模板 = 不存在（混着 A 自己的模板也不行）
        assertThatThrownBy(() -> MerchantContext.callAs(A, () -> freightApi.calculate(new FreightRequest("330000", List.of(
                new FreightLine(aTemplate, 1, 100, 0), new FreightLine(bTemplate, 1, 0, 0))))))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(FulfillmentErrorCode.FREIGHT_TEMPLATE_NOT_FOUND));
        // B 自己可以用
        assertThat(MerchantContext.callAs(B, () -> freightApi.calculate(
                new FreightRequest("330000", List.of(new FreightLine(bTemplate, 1, 0, 0))))).freightAmount()).isEqualTo(1000);
    }

    @Test
    void merchantACannotUpdateOrDeleteMerchantBsTemplates() throws Exception {
        long bTemplate = create(B, PIECE_TEMPLATE);

        putJson(BASE + "/" + bTemplate, owner(A), WEIGHT_TEMPLATE).andExpect(jsonPath("$.code").value(173001));
        mvc.perform(delete(BASE + "/" + bTemplate).header("Authorization", owner(A))).andExpect(jsonPath("$.code").value(173001));

        mvc.perform(get(BASE + "/" + bTemplate).header("Authorization", owner(B)))
                .andExpect(jsonPath("$.data.name").value("全国包邮（默认）"))
                .andExpect(jsonPath("$.data.chargeType").value("BY_PIECE"))
                .andExpect(jsonPath("$.data.rules.length()").value(3));
        assertThat(liveRuleCount(bTemplate)).isEqualTo(3);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM ful_freight_rule WHERE merchant_id = ?").param(A).query(Long.class).single())
                .as("A 的修改没有在任何地方写入规则").isZero();
    }

    @Test
    void merchantIdSuppliedByTheClientIsIgnored() throws Exception {
        long id = create(A, PIECE_TEMPLATE.replace("{\"name\"", "{\"merchantId\":\"" + B + "\",\"name\""));

        assertThat(jdbc.sql("SELECT merchant_id FROM ful_freight_template WHERE id = ?").param(id).query(Long.class).single())
                .isEqualTo(A);
        mvc.perform(get(BASE + "?merchantId=" + A).header("Authorization", owner(B))).andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void calculateWithoutMerchantContextFails() throws Exception {
        long id = create(A, PIECE_TEMPLATE);

        assertThat(MerchantContext.get()).isNull();
        assertThatThrownBy(() -> freightApi.calculate(new FreightRequest("330000", List.of(new FreightLine(id, 1, 0, 0)))))
                .hasRootCauseInstanceOf(MissingMerchantContextException.class);
    }
}
