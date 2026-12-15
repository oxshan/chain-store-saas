package com.chainstore.app.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;

/** 权限点（PRD 4.1 店长权限边界）与门店范围：店长只能访问本店，越权 403。 */
@Timeout(60)
class StaffPermissionTest extends StaffTestSupport {

    private static final String PROBE = "/api/merchant/v1/test-probe";
    private static final String SETTINGS_BODY = """
            {"expressEnabled":true,"pickupEnabled":true,"inventoryMode":null,"unpaidCancelMinutes":20,"autoConfirmDays":10,
             "pointsEarnPerYuan":2,"pointsPerYuan":200,"pointsMaxDeductRatio":30,"afterSaleDays":15,
             "pickupOverdueDays":2,"signedAutoConfirmDays":5}""";

    @Test
    void storeManagerIsReadOnlyForMembersMarketingAndShopSettings() throws Exception {
        long m = newMerchant();
        long store = newStore(m, "静安店");
        String manager = loginAs(m, "STORE_MANAGER", store);
        String owner = loginAs(m, "OWNER");
        String admin = loginAs(m, "ADMIN");

        // 只读可以
        expectOk(get(PROBE + "/members"), manager);
        expectOk(get(PROBE + "/coupons"), manager);
        expectOk(get("/api/merchant/v1/settings"), manager);
        // 调整积分、建券、改店铺设置：403
        expectForbidden(post(PROBE + "/members/1/points"), manager);
        expectForbidden(post(PROBE + "/coupons"), manager);
        expectForbidden(json(put("/api/merchant/v1/settings"),
                SETTINGS_BODY), manager);

        for (String token : List.of(owner, admin)) {
            expectOk(post(PROBE + "/members/1/points"), token);
            expectOk(post(PROBE + "/coupons"), token);
        }
        mvc.perform(auth(json(put("/api/merchant/v1/settings"),
                SETTINGS_BODY), owner)).andExpect(jsonPath("$.code").value(0));

        // 界面据此只读：有 view 没有 edit
        JsonNode permissions = data(mvc.perform(auth(get("/api/merchant/v1/me/context"), manager))).get("permissions");
        List<String> codes = new ArrayList<>();
        permissions.forEach(p -> codes.add(p.asString()));
        assertThat(codes).contains("member:view", "marketing:view", "shop-settings:view", "staff:manage", "product:store-edit",
                        "inventory:edit", "order:manage", "pickup:verify", "after-sale:manage")
                .doesNotContain("member:edit", "member:adjust-points", "marketing:edit", "shop-settings:edit", "store:edit", "product:edit");
    }

    @Test
    void clerkCannotSeeMembersMarketingOrStaff() throws Exception {
        long m = newMerchant();
        long store = newStore(m, "徐汇店");
        String clerk = loginAs(m, "CLERK", store);

        expectForbidden(get(PROBE + "/members"), clerk);
        expectForbidden(get(PROBE + "/coupons"), clerk);
        expectForbidden(get("/api/merchant/v1/staff"), clerk);
        expectOk(get(PROBE + "/stores/" + store + "/orders"), clerk);
    }

    @Test
    void storeManagerOnlySeesOwnStoresAndGets403ForOthers() throws Exception {
        long m = newMerchant();
        long mine = newStore(m, "静安店");
        long other = newStore(m, "徐汇店");
        long foreign = newStore(newMerchant(), "别家的店");
        String manager = loginAs(m, "STORE_MANAGER", mine);
        String owner = loginAs(m, "OWNER");

        expectOk(get(PROBE + "/stores/" + mine + "/orders"), manager);
        expectForbidden(get(PROBE + "/stores/" + other + "/orders"), manager);
        expectForbidden(get(PROBE + "/stores/" + foreign + "/orders"), manager);
        // 查询参数 storeId
        mvc.perform(auth(get(PROBE + "/orders").param("storeId", id(mine)), manager)).andExpect(jsonPath("$.data").value("scoped:1"));
        expectForbidden(get(PROBE + "/orders").param("storeId", id(other)), manager);
        // 请求体里的门店由业务代码校验
        expectOk(json(post(PROBE + "/stock-in"), "{\"storeId\":\"%d\"}".formatted(mine)), manager);
        expectForbidden(json(post(PROBE + "/stock-in"), "{\"storeId\":\"%d\"}".formatted(other)), manager);

        // 老板可访问全部门店
        expectOk(get(PROBE + "/stores/" + other + "/orders"), owner);
        mvc.perform(auth(get(PROBE + "/orders"), owner)).andExpect(jsonPath("$.data").value("all"));

        // /me/context 只列出可访问的门店
        JsonNode stores = data(mvc.perform(auth(get("/api/merchant/v1/me/context"), manager))).get("stores");
        assertThat(stores).hasSize(1);
        assertThat(stores.get(0).get("id").asString()).isEqualTo(id(mine));
        assertThat(stores.get(0).get("name").asString()).isEqualTo("静安店");
        JsonNode ownerStores = data(mvc.perform(auth(get("/api/merchant/v1/me/context"), owner))).get("stores");
        assertThat(ownerStores).hasSize(2);
    }

    @Test
    void storeAssignmentChangesTakeEffectWithoutRelogin() throws Exception {
        long m = newMerchant();
        long first = newStore(m, "一店");
        long second = newStore(m, "二店");
        String phone = randomPhone();
        long managerId = staff(m, account(phone, "店长", PASSWORD), "STORE_MANAGER", first);
        String manager = bearer(data(passwordLogin(phone, PASSWORD)).get("session"));
        String owner = loginAs(m, "OWNER");
        expectForbidden(get(PROBE + "/stores/" + second + "/orders"), manager);

        data(mvc.perform(auth(json(put("/api/merchant/v1/staff/" + managerId),
                "{\"role\":\"STORE_MANAGER\",\"storeIds\":[\"%d\"]}".formatted(second)), owner)));

        expectOk(get(PROBE + "/stores/" + second + "/orders"), manager);
        expectForbidden(get(PROBE + "/stores/" + first + "/orders"), manager);
    }

    private void expectOk(MockHttpServletRequestBuilder request, String token) throws Exception {
        mvc.perform(auth(request, token)).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
    }

    private void expectForbidden(MockHttpServletRequestBuilder request, String token) throws Exception {
        mvc.perform(auth(request, token)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(101002));
    }
}
