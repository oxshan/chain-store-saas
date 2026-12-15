package com.chainstore.app.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** 套餐管理。 */
class PlanApiTest extends PlatformTestSupport {

    @Test
    void createUpdateAndToggleAPlan() throws Exception {
        String name = unique("连锁标准版");
        long id = createPlan(name, 10, 500);

        JsonNode updated = data(asPlatform(jsonBody(put("/api/platform/v1/plans/" + id),
                "{\"name\":\" " + name + "-改 \",\"maxStores\":12,\"maxProducts\":800}")));
        assertThat(updated.get("name").asString()).isEqualTo(name + "-改");
        assertThat(updated.get("maxStores").asInt()).isEqualTo(12);
        assertThat(updated.get("maxProducts").asInt()).isEqualTo(800);
        assertThat(updated.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(updated.get("merchantCount").asInt()).isZero();

        asPlatform(jsonBody(patch("/api/platform/v1/plans/" + id + "/status"), "{\"status\":\"DISABLED\"}"))
                .andExpect(jsonPath("$.data.status").value("DISABLED"));
        asPlatform(get("/api/platform/v1/plans?status=DISABLED&pageSize=100&sort=id,desc"))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(id)))
                .andExpect(jsonPath("$.data.list[*].status").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is("DISABLED"))));
        asPlatform(get("/api/platform/v1/plans?status=ACTIVE&pageSize=100"))
                .andExpect(jsonPath("$.data.list[?(@.id=='" + id + "')]").isEmpty());
    }

    @Test
    void merchantCountReflectsMerchantsOnThePlan() throws Exception {
        long planId = createPlan(unique("计数版"), 3, 50);
        openMerchant(randomPhone(), "计数店一", "SINGLE", planId);
        openMerchant(randomPhone(), "计数店二", "CHAIN", planId);

        asPlatform(get("/api/platform/v1/plans?pageSize=100&sort=id,desc"))
                .andExpect(jsonPath("$.data.list[?(@.id=='" + planId + "')].merchantCount").value(2));
    }

    @Test
    void limitsAreValidated() throws Exception {
        asPlatform(jsonBody(post("/api/platform/v1/plans"), "{\"name\":\"\",\"maxStores\":0,\"maxProducts\":1000001}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[*].field")
                        .value(org.hamcrest.Matchers.containsInAnyOrder("name", "maxStores", "maxProducts")));
        asPlatform(jsonBody(patch("/api/platform/v1/plans/1/status"), "{\"status\":\"GONE\"}"))
                .andExpect(jsonPath("$.code").value(100002));
    }

    @Test
    void unknownPlanIsNotFound() throws Exception {
        asPlatform(jsonBody(put("/api/platform/v1/plans/987654321"), "{\"name\":\"x\",\"maxStores\":1,\"maxProducts\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(113004));
        asPlatform(jsonBody(patch("/api/platform/v1/plans/987654321/status"), "{\"status\":\"ACTIVE\"}"))
                .andExpect(jsonPath("$.code").value(113004));
    }

    @Test
    void merchantTokenCannotManagePlans() throws Exception {
        mvc.perform(jsonBody(post("/api/platform/v1/plans"), "{\"name\":\"x\",\"maxStores\":1,\"maxProducts\":1}")
                        .header("Authorization", merchantToken(7102L)))
                .andExpect(status().isUnauthorized());
    }
}
